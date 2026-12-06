package com.fincore.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PageRequestsTest {
    @Test
    void createsStablePagesWithMaximumSizeOfOneHundred() {
        var pageable = PageRequests.of(2, 100);

        assertEquals(2, pageable.getPageNumber());
        assertEquals(100, pageable.getPageSize());
        assertEquals("createdAt: DESC,id: DESC", pageable.getSort().toString());
    }

    @Test
    void rejectsNegativePageAndOversizedPage() {
        assertThrows(ApiException.class, () -> PageRequests.of(-1, 10));
        assertThrows(ApiException.class, () -> PageRequests.of(0, 101));
    }
}
