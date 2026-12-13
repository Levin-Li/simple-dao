package com.levin.commons.dao.support;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DefaultPagingDataTest {
    @Test
    void knownTotalsDistinguishFullLastPageFromFullIntermediatePage() {
        var page = new DefaultPagingData<>(List.of(1, 2)).setPageIndex(2).setPageSize(2);
        assertTrue(page.hasMore());
        assertFalse(page.setTotals(4L).hasNext());
        assertTrue(page.setTotals(5L).isHasMore());
        assertFalse(page.setPageIndex(Integer.MAX_VALUE).setTotals(4_294_967_294L).hasMore());
    }

    @Test
    void emptyUnpagedAndCountOnlyResultsHaveNoNextPage() {
        var page = new DefaultPagingData<Integer>().setPageIndex(1).setPageSize(2).setTotals(10L);
        assertFalse(page.hasMore());
        assertFalse(page.setItems(List.of()).hasMore());
        assertFalse(page.setItems(List.of(1)).setPageSize(-1).hasMore());
        assertFalse(page.setPageSize(0).hasMore());
        assertFalse(page.setPageSize(2).setTotals(-1L).hasMore());
    }
}
