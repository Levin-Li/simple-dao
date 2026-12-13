package com.levin.commons.baseline;

import com.levin.commons.dao.*;
import com.levin.commons.dao.annotation.*;
import com.levin.commons.dao.annotation.misc.Fetch;
import com.levin.commons.dao.annotation.select.Select;
import com.levin.commons.dao.annotation.stat.*;
import com.levin.commons.dao.annotation.update.Update;
import com.levin.commons.dao.exception.StatementBuildException;
import com.levin.commons.dao.support.SimplePaging;
import org.junit.jupiter.api.Test;
import org.springframework.dao.IncorrectResultSizeDataAccessException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 手册进阶基准，所有数值与版本都从数据库重新读取。 */
class GuideAdvancedBaselineTest extends GuideDatabase {

    @TargetOption(entityClass = Purchase.class, alias = "o")
    static class VersionedChange {
        @Eq(require = true) Long id;
        @Eq(value = "status", require = true) String expectedStatus = "PAID";
        @Eq(value = "revision", require = true)
        @Update(value = "revision", incrementMode = true, paramExpr = "1", condition = "")
        Integer expectedRevision;
    }

    @TargetOption(entityClass = Purchase.class, alias = "o")
    static class AppendEvent extends VersionedChange {
        @Update(value = "events", incrementMode = true, require = true)
        Map<String, Object> event;
        @Ignore boolean writeMemo;
        @Update(value = "memo", condition = "#writeMemo && #_isUpdate", incrementMode = true)
        String suffix;
    }

    @Test
    void u12_jsonAndConditionalStringAppendShareTheSameVersion() {
        var req = new AppendEvent();
        req.id = 1L;
        req.expectedRevision = 7;
        req.event = Map.of("step", 1);
        req.suffix = "first";
        req.writeMemo = true;
        dao.uniqueUpdateByQueryObj(req);
        assertFalse(dao.singleUpdateByQueryObj(req));
        req.expectedRevision = 8;
        req.writeMemo = false;
        req.event = Map.of("step", 2);
        dao.uniqueUpdateByQueryObj(req);
        req.expectedRevision = 9;
        req.writeMemo = true;
        req.event = Map.of("step", 3);
        req.suffix = "-last";
        dao.uniqueUpdateByQueryObj(req);
        assertBalance(1L, "20", 10);
        assertTrue(jdbc.queryForObject("""
                select memo='first-last' and events='[{"step":1},{"step":2},{"step":3}]'::jsonb
                from pg_temp.guide_order where id=1
                """, Boolean.class));
    }

    @TargetOption(entityClass = Purchase.class, alias = "o")
    static class AdjustAmount extends VersionedChange {
        @Update(value = "amount", incrementMode = true, convertNullValueForIncrementMode = false, require = true)
        BigDecimal delta;

        AdjustAmount(long id, Integer revision, String delta) {
            this.id = id;
            this.expectedRevision = revision;
            this.delta = delta == null ? null : new BigDecimal(delta);
        }
    }

    private void assertBalance(long id, String amount, int revision) {
        var row = jdbc.queryForMap("select amount,revision from pg_temp.guide_order where id=?", id);
        assertEquals(revision, row.get("revision"));
        if (amount == null) assertNull(row.get("amount"));
        else assertEquals(0, new BigDecimal(amount).compareTo((BigDecimal) row.get("amount")), row.toString());
    }

    @Test
    void u12_incrementAndVersionChangeTogether() {
        var change = new AdjustAmount(1L, 7, "5.25");
        assertTrue(dao.singleUpdateByQueryObj(change));
        assertBalance(1L, "25.25", 8);
        assertFalse(dao.singleUpdateByQueryObj(change));
        assertThrows(IncorrectResultSizeDataAccessException.class, () -> dao.uniqueUpdateByQueryObj(change));
        assertBalance(1L, "25.25", 8);
        dao.uniqueUpdateByQueryObj(new AdjustAmount(1L, 8, "-2.75"));
        assertBalance(1L, "22.50", 9);
    }

    @Test
    void u12_wrongStateOrTenantChangesNeitherColumn() {
        assertFalse(dao.singleUpdateByQueryObj(new AdjustAmount(2L, 7, "5")));
        assertFalse(dao.singleUpdateByQueryObj(new AdjustAmount(9L, 7, "5")));
        assertBalance(2L, "120", 7);
        assertBalance(9L, "999", 7);
    }

    @Test
    void u12_missingInputsCannotAdvanceVersion() {
        var noId = new AdjustAmount(1L, 7, "5");
        noId.id = null;
        for (var req : List.of(noId, new AdjustAmount(1L, null, "5"), new AdjustAmount(1L, 7, null))) {
            assertThrows(StatementBuildException.class, () -> dao.singleUpdateByQueryObj(req));
        }
        assertBalance(1L, "20", 7);
    }

    @TargetOption(entityClass = Purchase.class, alias = "o")
    static class NullableAmount extends VersionedChange {
        @Update(value = "amount", incrementMode = true, require = true)
        BigDecimal delta = new BigDecimal("3.50");
    }

    @Test
    void u12_nullBalanceAndRollback() {
        tx.executeWithoutResult(status -> {
            var change = new NullableAmount();
            change.id = 7L;
            change.expectedRevision = 7;
            dao.uniqueUpdateByQueryObj(change);
            assertBalance(7L, "3.50", 8);
            status.setRollbackOnly();
        });
        assertBalance(7L, null, 7);
    }

    @Test
    void u12_programmaticVersionCheckAndExtraBusinessCondition() {
        assertEquals(0, dao.updateTo(Purchase.class).set(true, true, "amount", -25)
                .set(true, true, "revision", 1).eq("id", 1L).eq("revision", 7).gte("amount", 25).update());
        assertBalance(1L, "20", 7);
        assertEquals(1, dao.updateTo(Purchase.class).set(true, true, "amount", -5)
                .set(true, true, "revision", 1).eq("id", 1L).eq("revision", 7).gte("amount", 5).update());
        assertBalance(1L, "15", 8);
    }

    static final String ON = "o.org = g.code and o.tenant = g.tenant";

    @lombok.Data
    @TargetOption(entityClass = Purchase.class, alias = "o",
            joinOptions = @JoinOption(entityClass = Organization.class, alias = "g",
                    type = Fetch.JoinType.Inner, onExpr = ON))
    static class OrderDetail {
        @Select(value = "id", domain = "o") Long orderId;
        @Select(value = "id", domain = "g") Long orgId;
        @Select(value = "name", domain = "g") String orgName;
        @Eq(value = "status", domain = "o") String status = "PAID";
        @Eq(value = "code", domain = "g") String code;
    }

    @Test
    void u13_innerJoinUsesCorrectAliasAndTenant() {
        OrderDetail req = new OrderDetail();
        var query = dao.<Purchase>forSelect(req).orderByAsc("o.id");
        var page = query.findPaging(OrderDetail.class, new SimplePaging().setPageSize(3).setRequireTotals(true));
        assertEquals(4L, page.getTotals());
        assertEquals(List.of(1L, 4L, 7L), page.getItems().stream().map(OrderDetail::getOrderId).toList());
        assertEquals(List.of(11L, 11L, 13L), page.getItems().stream().map(OrderDetail::getOrgId).toList());
        req.code = "C";
        var rows = dao.findByQueryObj(OrderDetail.class, req);
        assertEquals(List.of("Gamma", "Gamma"), rows.stream().map(OrderDetail::getOrgName).toList());
    }

    @lombok.Data
    @TargetOption(entityClass = Organization.class, alias = "g",
            joinOptions = @JoinOption(entityClass = Purchase.class, alias = "o",
                    type = Fetch.JoinType.Left, onExpr = ON))
    static class OrganizationReport {
        @GroupBy(value = "name", domain = "g") String orgName;
        @Count(value = "id", domain = "o") Long orders;
        @Sum(value = "amount", domain = "o", whenExpr = "o.status = :paidState") BigDecimal paid;
        @Avg(value = "amount", domain = "o") Double average;
        @Min(value = "amount", domain = "o") BigDecimal lowest;
        @Max(value = "amount", domain = "o") BigDecimal highest;
        @Ignore @CtxVar String paidState = "PAID";
    }

    @Test
    void u14_leftJoinAggregatePreservesEmptyOrganization() {
        var query = dao.<Organization>forSelect(new OrganizationReport()).orderByAsc("g.name");
        var page = query.findPaging(OrganizationReport.class, new SimplePaging().setPageSize(4).setRequireTotals(true));
        assertEquals(4L, page.getTotals());
        var rows = page.getItems();
        assertEquals(List.of("Alpha", "Beta", "Empty", "Gamma"), rows.stream().map(OrganizationReport::getOrgName).toList());
        assertEquals(List.of(4L, 2L, 0L, 2L), rows.stream().map(OrganizationReport::getOrders).toList());
        assertEquals(List.of(60, 0, 0, 30), rows.stream().map(r -> r.paid.intValueExact()).toList());
        assertEquals(65.0, rows.get(0).average);
        assertEquals(20, rows.get(0).lowest.intValueExact());
        assertEquals(120, rows.get(0).highest.intValueExact());
        assertNull(rows.get(2).average);
        assertNull(rows.get(2).lowest);
        assertNull(rows.get(2).highest);
        assertEquals(30.0, rows.get(3).average);
    }

    @Test
    void u14_havingAndPagingCountOnlyMatchingGroups() {
        var query = dao.<Organization>forSelect(new OrganizationReport())
                .having("count(o.id) >= :?", 2L).orderByDesc("sum(o.amount)");
        var paging = new SimplePaging().setRequireTotals(true).setPageSize(2);
        var first = query.findPaging(OrganizationReport.class, paging);
        assertEquals(3L, first.getTotals());
        assertEquals(List.of("Alpha", "Beta"), first.getItems().stream().map(OrganizationReport::getOrgName).toList());
        var last = query.findPaging(OrganizationReport.class, paging.setPageIndex(2));
        assertEquals(3L, last.getTotals());
        assertEquals("Gamma", last.getFirst().orgName);
        assertFalse(last.hasMore());
    }

    static class RuntimeFilter {
        @Ignore @CtxVar(varName = "lowerBound", value = "#_fieldVal + 1")
        Integer start = 1;

        @Where(paramExpr = "m.id >= ${:lowerBound} and m.id < ${:upperBound}", condition = "#_isQuery")
        Boolean range = true;

        @Eq(value = "enabled", domain = "#!spel: #tableAlias", condition = "#_isQuery && #_fieldVal != null")
        Boolean enabled = true;
    }

    @Test
    void u15_contextExportSpelAndPositionalBindings() {
        var req = new RuntimeFilter();
        var query = dao.selectFrom(Material.class, "m")
                .setContext(new java.util.HashMap<>(Map.of("tableAlias", "m", "upperBound", 5)))
                .appendByQueryObj(req).orderByAsc("id");
        assertEquals(List.of(2L, 3L, 4L), query.find(Material.class).stream().map(m -> m.id).toList());
        assertEquals(3L, query.count());
        assertEquals(1, req.start);
    }

    @Test
    void u15_namedValuesAndTrustedColumnReplacement() {
        jdbc.update("update pg_temp.guide_material set name=? where id=1", "O'Neil");
        var query = dao.selectFrom(Material.class, "m")
                .setContext(Map.of("column", "m.name", "term", "O'Neil"))
                .where("${column} = :term");
        assertFalse(query.genFinalStatement().contains("O'Neil"));
        assertEquals(1L, query.findUnique(Material.class).id);
        assertEquals(1L, query.count());
    }

    @Test
    void u15_fieldMarkerAndCurrentValueInUpdate() {
        var selected = dao.selectFrom(Material.class, "m")
                .where("F$:m.prodOrg = :?", "A").orderByAsc("id").find(Material.class);
        assertEquals(List.of(1L, 3L, 5L, 6L), selected.stream().map(m -> m.id).toList());
        dao.uniqueUpdateByQueryObj(new ComputedChange());
        assertBalance(1L, "27.50", 8);
    }

    @TargetOption(entityClass = Purchase.class, alias = "o")
    static class ComputedChange extends VersionedChange {
        @Update(value = "amount", paramExpr = "o.${_name} + ${:_val}", require = true)
        BigDecimal delta = new BigDecimal("7.50");

        ComputedChange() {
            id = 1L;
            expectedRevision = 7;
        }
    }

    @Test
    void u15_threadGlobalAndStrictExpressionScope() {
        String key = "guideMinId";
        var global = DaoContext.globalContext.getAll(false);
        var thread = DaoContext.threadContext.getAll(false);
        boolean hadGlobal = global.containsKey(key), hadThread = thread.containsKey(key);
        Object oldGlobal = global.get(key), oldThread = thread.get(key);
        try {
            global.put(key, 1L);
            thread.remove(key);
            assertEquals(1L, com.levin.commons.dao.util.ExprUtils.<Long>evalSpEL(null, "#" + key, null));
            thread.put(key, 2L);
            assertEquals(2L, com.levin.commons.dao.util.ExprUtils.<Long>evalSpEL(null, "#" + key, null));
            com.levin.commons.utils.ExpressionUtils.withRestrictedVariableResolvers(List.of(), () -> {
                assertNull(com.levin.commons.dao.util.ExprUtils.evalSpEL(null, "#" + key, null));
                assertEquals(1L, dao.selectFrom(Material.class, "m")
                        .setContext(Map.of(key, 6L)).where("m.id > :guideMinId").count());
                return null;
            });
            assertEquals(2L, com.levin.commons.dao.util.ExprUtils.<Long>evalSpEL(null, "#" + key, null));
        } finally {
            if (hadGlobal) global.put(key, oldGlobal); else global.remove(key);
            if (hadThread) thread.put(key, oldThread); else thread.remove(key);
        }
    }
}
