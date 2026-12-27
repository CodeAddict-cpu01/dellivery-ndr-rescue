package com.dellivery.ndrrescue.controller;

import com.dellivery.ndrrescue.service.OpsQueryService;
import com.dellivery.ndrrescue.service.TenantService;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReviewerControllerTest {
    @Test void disabledByFlagDoesNotTouchServices() {
        var tenants = mock(TenantService.class);
        var queries = mock(OpsQueryService.class);
        assertEquals(404, new ReviewerController(tenants, queries, false).summary().getStatusCode().value());
        verifyNoInteractions(tenants, queries);
    }

    @Test void allowsOnlyNumericAggregateFieldsFromDefaultTenant() {
        var tenants = mock(TenantService.class);
        var queries = mock(OpsQueryService.class);
        when(tenants.findDefaultReviewerTenantId()).thenReturn(7L);
        when(queries.reviewerMetrics(7L)).thenReturn(Map.of(
                "total_ndrs", 543L, "contacted", 3L, "resolved", 2L,
                "awb", "PRIVATE", "messages", "PRIVATE", "rescue_actions", "PRIVATE"));
        var response = new ReviewerController(tenants, queries, true).summary();
        assertEquals(200, response.getStatusCode().value());
        assertEquals("no-store", response.getHeaders().getFirst("Cache-Control"));
        var metrics = (Map<?,?>) response.getBody().get("metrics");
        assertEquals(8, metrics.size());
        assertEquals(543L, metrics.get("total_ndrs"));
        assertNull(metrics.get("rescue_actions"));
        assertFalse(metrics.containsKey("awb"));
        assertFalse(metrics.containsKey("messages"));
        verify(queries).reviewerMetrics(7L);
        verifyNoMoreInteractions(queries);
    }

    @Test void missingTenantDoesNotCreateOrQueryOne() {
        var tenants = mock(TenantService.class);
        var queries = mock(OpsQueryService.class);
        assertEquals(503, new ReviewerController(tenants, queries, true).summary().getStatusCode().value());
        verifyNoInteractions(queries);
    }

    @Test void failureDoesNotExposeExceptionDetails() {
        var tenants = mock(TenantService.class);
        var queries = mock(OpsQueryService.class);
        when(tenants.findDefaultReviewerTenantId()).thenThrow(new IllegalStateException("PRIVATE"));
        var response = new ReviewerController(tenants, queries, true).summary();
        assertEquals(503, response.getStatusCode().value());
        assertFalse(response.getBody().toString().contains("PRIVATE"));
    }
}