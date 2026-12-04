package dev.shop.order.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.shop.common.api.ApiException;
import dev.shop.common.event.EventCodec;
import dev.shop.common.event.Outbox;
import dev.shop.common.event.SagaData.PaymentMode;
import dev.shop.order.dto.OrderDtos.Create;
import dev.shop.order.dto.OrderDtos.Item;
import dev.shop.order.repository.OrderRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderServiceTest {
    private OrderService service(OrderRepository orders, ProductClient products) {
        return new OrderService(orders, products, mock(Outbox.class), new EventCodec(new ObjectMapper()),
                new SimpleMeterRegistry(), mock(PlatformTransactionManager.class));
    }

    @Test
    void createRejectsQuantityAboveLimit() {
        var service = service(mock(OrderRepository.class), new ProductClient("http://127.0.0.1:9"));
        var input = new Create(List.of(new Item(UUID.randomUUID(), 1001)), PaymentMode.SUCCESS);

        var error = assertThrows(ApiException.class, () -> service.create(UUID.randomUUID(), "idempotency-key", input));

        assertEquals(400, error.status().value());
    }

    @Test
    void catalogFailureDoesNotTakeTheIdempotencyLock() {
        var orders = mock(OrderRepository.class);
        var products = mock(ProductClient.class);
        var productId = UUID.randomUUID();
        when(products.quote(productId)).thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Catalog unavailable"));
        var service = service(orders, products);

        var error = assertThrows(ApiException.class, () -> service.create(UUID.randomUUID(), "idempotency-key",
                new Create(List.of(new Item(productId, 1)), PaymentMode.SUCCESS)));

        assertEquals(503, error.status().value());
        verify(orders, never()).lockKey(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void listAllRejectsUnknownState() {
        var service = service(mock(OrderRepository.class), new ProductClient("http://127.0.0.1:9"));

        var error = assertThrows(ApiException.class, () -> service.listAll("SHIPPED", 0, 20));

        assertEquals(400, error.status().value());
    }

    @Test
    void listReturnsAPageWithTheTotal() {
        var orders = mock(OrderRepository.class);
        var userId = UUID.randomUUID();
        when(orders.list(userId, 0, 20)).thenReturn(List.of());
        when(orders.count(userId)).thenReturn(4L);
        var page = service(orders, mock(ProductClient.class)).list(userId, 0, 20);

        assertEquals(4, page.totalElements());
        assertEquals(0, page.content().size());
    }
}
