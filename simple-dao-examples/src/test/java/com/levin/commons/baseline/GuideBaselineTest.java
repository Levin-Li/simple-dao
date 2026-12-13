package com.levin.commons.baseline;

import com.levin.commons.dao.*;
import com.levin.commons.dao.annotation.*;
import com.levin.commons.dao.annotation.logic.OR;
import com.levin.commons.dao.annotation.misc.Case;
import com.levin.commons.dao.annotation.select.Select;
import com.levin.commons.dao.annotation.stat.*;
import com.levin.commons.dao.annotation.update.Update;
import com.levin.commons.dao.exception.DaoSecurityException;
import com.levin.commons.dao.support.SimplePaging;
import com.levin.commons.dao.support.JpaDaoImpl;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static com.levin.commons.dao.DaoLogicGroup.LogicOp.AND;
import static org.junit.jupiter.api.Assertions.*;

/** 6.0 用户手册行为基线。先由 4.4 运行时执行，升级时保留数据和断言，替换旧语法。 */
@Isolated
@DirtiesContext
@ActiveProfiles("dev")
@SpringBootTest(classes = GuideBaselineTest.Config.class, properties = {
        "spring.jpa.hibernate.ddl-auto=none", "spring.jpa.generate-ddl=false",
        "spring.jpa.properties.hibernate.query.hql.json_functions_enabled=true",
        "com.levin.commons.service.support.DefaultSpringMvcEnumFormatterConfiguration.enabled=false",
        "com.levin.commons.service.support.DefaultSpringMvcJsonDeserializerConfiguration.enabled=false"
})
class GuideBaselineTest {
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = GuideBaselineTest.class)
    static class Config {
        @Bean
        Confirmation confirmation(SimpleDao dao) {
            return new Confirmation(dao);
        }

        @Bean
        JpaDao dao() {
            return new JpaDaoImpl();
        }

        @Bean
        SingleConnectionDataSource dataSource(DataSourceProperties properties) {
            return new SingleConnectionDataSource(properties.getUrl(), properties.getUsername(),
                    properties.getPassword(), true);
        }
    }

    @Entity @Table(name = "guide_material")
    public static class Material {
        @Id public Long id;
        public String tenant, name, code, prodOrg, prodUser, salesOrg, salesUser, creator;
        public Boolean enabled;
        @JdbcTypeCode(SqlTypes.JSON) public Map<String, Object> profile;
        @JdbcTypeCode(SqlTypes.JSON) public Map<String, Object> history;
    }

    @Entity @Table(name = "guide_order")
    public static class Purchase {
        @Id public Long id;
        public String tenant, org, status;
        public BigDecimal amount;
        public Boolean deleted, vip;
        public Integer revision;
    }

    @Entity @Table(name = "guide_log")
    public static class OrderLog {
        @Id public Long id;
        public String action;
    }

    @Autowired SimpleDao dao;
    @Autowired SingleConnectionDataSource source;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired Confirmation confirmation;

    private MandatoryConditionProvider previous;

    @BeforeEach
    void seed() {
        previous = MandatoryConditions.getProvider();
        new ResourceDatabasePopulator(new ClassPathResource("guide6/fixtures.sql")).execute(source);
        var tenant = MandatoryCondition.ofBranches(List.of(Map.of("tenant", List.of("T1"))));
        MandatoryConditions.setProvider((type, action) -> type == Material.class || type == Purchase.class
                ? tenant : MandatoryCondition.unrestricted());
    }

    @AfterEach
    void restoreScope() {
        MandatoryConditions.setProvider(previous);
    }

    @TargetOption(entityClass = Material.class, alias = "m")
    static class SearchReq {
        @OR(autoClose = true) @Contains("name") @Contains("code") String keyword = "blue";
        @Eq Boolean enabled = true;
    }

    private SelectDao<Material> materials(Object... filters) {
        return dao.selectFrom(Material.class, "m").appendByQueryObj(filters).orderByAsc("id");
    }

    private static List<Long> ids(List<Material> rows) {
        return rows.stream().map(row -> row.id).toList();
    }

    static class NameOnly {
        @Contains("name") String keyword = "blue";
        @Eq Boolean enabled = true;
    }

    @Test
    void u01_keywordAndPaging() {
        SearchReq req = new SearchReq();
        assertEquals(List.of(1L, 4L), ids(materials(new NameOnly()).find(Material.class)));
        var paging = new SimplePaging().setRequireTotals(true).setPageSize(2);
        var first = materials(req).findPaging(Material.class, paging);
        assertEquals(4L, first.getTotals());
        assertEquals(List.of(1L, 2L), ids(first.getItems()));
        assertTrue(first.hasMore());
        var last = materials(req).findPaging(Material.class, paging.setPageIndex(2));
        assertEquals(List.of(4L, 6L), ids(last.getItems()));
        assertFalse(last.hasMore());
        req.enabled = false;
        assertEquals(List.of(5L), ids(materials(req).find(Material.class)));
        req.enabled = null;
        assertEquals(List.of(1L, 2L, 4L, 5L, 6L), ids(materials(req).find(Material.class)));
        req.enabled = true;
        req.keyword = "";
        assertEquals(6L, materials(req).count());
    }

    @DaoLogicGroup(name = "visible", logicOp = DaoLogicGroup.LogicOp.OR, minConditions = 1, unless = "1=2")
    @DaoLogicGroup(name = "production", parent = "visible", logicOp = AND, minConditions = 2, unless = "1=2")
    @DaoLogicGroup(name = "sales", parent = "visible", logicOp = AND, minConditions = 2, unless = "1=2")
    static class MaterialScope {
        @In(value = "prodOrg", group = "production")
        @In(value = "salesOrg", group = "sales")
        List<String> orgIds = List.of("A");
        @Eq(value = "prodUser", group = "production")
        @Eq(value = "salesUser", group = "sales")
        @Eq(value = "creator", group = "visible")
        String userId = "U";
    }

    static class MaterialQuery extends MaterialScope {
        @Eq Boolean enabled = true;
    }

    @Test
    void u02_listCountAndWritesUseTheSameVisibleIds() {
        var req = new MaterialQuery();
        assertEquals(3L, materials(req).count());
        assertEquals(3, dao.updateTo(Material.class).appendByQueryObj(req).set("code", "matched").update());
        assertEquals(List.of(1L, 2L, 4L), jdbc.queryForList(
                "select id from pg_temp.guide_material where code='matched' order by id", Long.class));
        assertEquals(3, dao.deleteFrom(Material.class).appendByQueryObj(req).delete());
        assertEquals(List.of(3L, 5L, 6L, 7L, 8L), jdbc.queryForList(
                "select id from pg_temp.guide_material order by id", Long.class));
    }

    @Test
    void u02_matchingPairsAndMissingScope() {
        var req = new MaterialQuery();
        assertEquals(List.of(1L, 2L, 4L), ids(materials(req).find(Material.class)));
        req.orgIds = List.of();
        assertEquals(List.of(4L), ids(materials(req).find(Material.class)));
        req.userId = null;
        req.orgIds = List.of("A", "B");
        assertEquals(0L, materials(req).count());
    }

    @DaoLogicGroup(name = "visible", logicOp = DaoLogicGroup.LogicOp.OR, minConditions = 1, unless = "1=2")
    static class MixedReq {
        @OR(autoClose = true, condition = "#searchParticipants")
        @Eq("prodUser") @Eq("salesUser") @Eq(value = "creator", group = "visible")
        String userId = "U";
        @In(value = "prodOrg", group = "visible") List<String> orgIds = List.of("A");
        @Ignore boolean searchParticipants = true;
        @Eq Boolean enabled = true;
    }

    @Test
    void u03_explicitGroupSurvivesDisabledLocalOr() {
        var req = new MixedReq();
        assertEquals(List.of(1L, 3L), ids(materials(req).find(Material.class)));
        req.searchParticipants = false;
        assertEquals(List.of(1L, 3L, 4L, 6L), ids(materials(req).find(Material.class)));
    }

    // 4.4 需要显式标记嵌套请求，6.0 按 U4 直接识别。
    @TargetOption(entityClass = Material.class, alias = "m")
    static class Contact {
        @Eq("prodUser") String production = "U";
        @Eq("salesUser") String sales = "U";
    }

    static class Filter {
        @OR(autoClose = true) Contact contact = new Contact();
        @Eq Boolean enabled = true;
    }

    @Test
    void u04_nestedAndProgrammaticFiltersAgree() {
        List<Long> expected = List.of(1L, 2L, 3L);
        assertEquals(expected, ids(materials(new Filter()).find(Material.class)));
        Consumer<SelectDao<Material>> participants = q -> q.or().eq("prodUser", "U").eq("salesUser", "U").end();
        assertEquals(expected, ids(materials(participants).eq("enabled", true).find(Material.class)));
        assertEquals(List.of(4L, 6L), ids(materials(new SearchReq()).gt("id", 2L).find(Material.class)));
    }

    static class BothPaths {
        @Update(value = "profile", jsonPath = "$.nickname")
        @Eq(value = "history", jsonPath = "$.oldNickname")
        String nickname = "Ana";
    }

    static class RenameReq {
        @Eq(value = "history", jsonPath = "$.oldNickname")
        String nickname = "Ana";
    }

    @Test
    void u05_updateJsonOnlyWhenBothHistoryAndTenantMatch() {
        var statement = dao.updateTo(Material.class).appendByQueryObj(new BothPaths()).eq("id", 1L);
        String hql = statement.genFinalStatement();
        assertTrue(hql.contains("json_set(profile, '$.nickname'"), hql);
        assertTrue(hql.contains("json_value(cast(history as json), '$.oldNickname')"), hql);

        // 4.4 对 JSON 列的 @Update 会把普通字符串当作已编码文档，基线用链式赋值。
        RenameReq req = new RenameReq();
        for (long id : List.of(1L, 2L, 7L)) {
            int changed = tx.execute(status -> dao.updateTo(Material.class)
                    .jsonSet("profile", "$.nickname", req.nickname)
                    .appendByQueryObj(req).eq("id", id).update());
            assertEquals(id == 1 ? 1 : 0, changed);
        }
        assertEquals(List.of("Ana", "old", "old"), jdbc.queryForList(
                "select profile->>'nickname' from pg_temp.guide_material where id in (1,2,7) order by id", String.class));
        assertEquals(8, jdbc.queryForObject(
                "select count(*) from pg_temp.guide_material where profile->'keep' = '7'::jsonb", Integer.class));
    }

    static class NameFilter {
        @Eq(value = "name", fieldFuncs = {@Func("trim"), @Func("lower")},
                paramFuncs = {@Func(value = "cast", suffix = " as String)"), @Func("trim"), @Func("lower")})
        String input = " Ana ";
    }

    static class Level {
        @Select(value = "amount", fieldCases = @Case(column = "", whenOptions = {
                @Case.When(whenExpr = "o.amount >= 90", thenExpr = "'优秀'"),
                @Case.When(whenExpr = "o.amount >= 60", thenExpr = "'及格'")
        }, elseExpr = "'不及格'"))
        String level;
    }

    @Test
    void u06_transformBothOperandsAndRespectCaseOrder() {
        jdbc.update("update pg_temp.guide_material set name='ana' where id=1");
        assertEquals(List.of(1L), ids(materials(new NameFilter()).find(Material.class)));
        jdbc.update("update pg_temp.guide_order set amount=case id when 1 then 90 when 2 then 60 else 59 end where id<=3");
        var levels = dao.selectFrom(Purchase.class, "o").appendByQueryObj(new Level())
                .lte("id", 3L).orderByAsc("id").find(String.class);
        assertEquals(List.of("优秀", "及格", "不及格"), levels);
        // 4.4 的参数 CASE 不支持两次引用原操作数，使用等价的绑定片段。
        jdbc.update("update pg_temp.guide_order set vip=true where id=1");
        var selected = dao.selectFrom(Purchase.class, "o")
                .where("o.amount > case when o.vip=true then :? * 0.8 else :? end", 100, 100)
                .lt("id", 7L).orderByAsc("id").find(Purchase.class);
        assertEquals(List.of(1L), selected.stream().map(row -> row.id).toList());
    }

    static final String HIT = "o.deleted = false and (o.status = 'PAID' or (o.status = 'DONE' and o.amount > :minAmount))";

    @lombok.Data
    static class Report {
        @Ignore BigDecimal minAmount = new BigDecimal("100");
        @GroupBy String org;
        @Count Long total;
        @Count(whenExpr = HIT) Long hits;
        @Count(value = "amount", whenExpr = HIT) Long nonNull;
        @Sum(value = "amount", whenExpr = HIT) BigDecimal qualified;
        @Avg(value = "amount", whenExpr = HIT) Double average;
        @Min(value = "amount", whenExpr = HIT) BigDecimal lowest;
        @Max(value = "amount", whenExpr = HIT) BigDecimal highest;
    }

    @Test
    void u07_conditionalMetricsKeepZeroHitGroupsAndCountNullsCorrectly() {
        var query = dao.selectFrom(Purchase.class, "o").appendByQueryObj(new Report()).orderByAsc("org");
        var page = query.findPaging(Report.class, new SimplePaging().setRequireTotals(true).setPageSize(3));
        assertEquals(3L, page.getTotals());
        assertEquals(3, page.getItems().size());
        assertReport(page.getItems().get(0), "A", 4, 2, 2, 140, 70.0, 20, 120);
        assertReport(page.getItems().get(1), "B", 2, 0, 0, 0, null, null, null);
        assertReport(page.getItems().get(2), "C", 2, 2, 1, 30, 30.0, 30, 30);
    }

    private static void assertReport(Report row, String org, long total, long hits, long nonNull,
                                     int sum, Double avg, Integer min, Integer max) {
        assertEquals(org, row.org);
        assertEquals(total, row.total);
        assertEquals(hits, row.hits);
        assertEquals(nonNull, row.nonNull);
        assertEquals(sum, row.qualified.intValueExact());
        assertEquals(avg, row.average);
        assertEquals(min, row.lowest == null ? null : row.lowest.intValueExact());
        assertEquals(max, row.highest == null ? null : row.highest.intValueExact());
    }

    @Test
    void u07_havingCountsGroupsAfterFiltering() {
        var query = dao.selectFrom(Purchase.class, "o").appendByQueryObj(new Report())
                .having("sum(case when " + HIT + " then o.amount else 0 end) >= :?", new BigDecimal("30"))
                .orderByAsc("org");
        var paging = new SimplePaging().setPageSize(1).setRequireTotals(true);
        var first = query.findPaging(Report.class, paging);
        assertEquals(2L, first.getTotals());
        assertEquals("A", first.getFirst().org);
        assertTrue(first.hasMore());
        var second = query.findPaging(Report.class, paging.setPageIndex(2));
        assertEquals("C", second.getFirst().org);
        assertFalse(second.hasMore());
    }

    static class ReportReq {
        @Ignore @CtxVar(varName = "minAmount", forceOverride = false)
        BigDecimal threshold = new BigDecimal("100");
        @Ignore @CtxVar(forceOverride = false) Boolean showAmount = true;
    }

    @lombok.Data
    static class Metrics {
        @Count Long total;
        @Sum(value = "amount", condition = "#showAmount == true", whenExpr = "o.amount >= :minAmount")
        BigDecimal largeAmount;
    }

    @Test
    void u08_temporaryContextDoesNotChangeTheNextReport() {
        jdbc.update("update pg_temp.guide_order set amount=case id when 1 then 80 when 2 then 120 else 600 end where id<=3");
        var req = new ReportReq();
        assertEquals(720, metrics(req, Map.of()).largeAmount.intValueExact());
        assertEquals(600, metrics(req, Map.of("minAmount", new BigDecimal("500"))).largeAmount.intValueExact());
        assertEquals(720, metrics(req, Map.of()).largeAmount.intValueExact());
        assertEquals(new BigDecimal("100"), req.threshold);
        assertNull(metrics(req, Map.of("showAmount", false)).largeAmount);
    }

    private Metrics metrics(ReportReq req, Map<String, Object> vars) {
        var report = dao.selectFrom(Purchase.class, "o").setContext(new java.util.HashMap<>(vars))
                .appendByQueryObj(req, Metrics.class).lte("id", 3L).findUnique(Metrics.class);
        assertEquals(3L, report.total);
        return report;
    }

    @Test
    void u09_pageAndCountStayScopedEvenWithoutBusinessFilters() {
        var page = materials().findPaging(Material.class, new SimplePaging().setRequireTotals(true).setPageSize(20));
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L, 6L, 8L), ids(page.getItems()));
        assertEquals(7L, page.getTotals());
        assertFalse(page.hasMore());
        assertThrows(DaoSecurityException.class, () -> materials().limit(0, Integer.MAX_VALUE).find(Material.class));
        assertThrows(DaoSecurityException.class, () -> dao.updateTo(Material.class).set("enabled", false).genFinalStatement());
        assertThrows(DaoSecurityException.class, () -> dao.deleteFrom(Material.class).delete());
    }

    @Test
    void u09_singleAndUniqueEnforceCardinality() {
        assertFalse(dao.updateTo(Material.class).set("name", "other").eq("id", 7L).singleUpdate());
        assertThrows(IncorrectResultSizeDataAccessException.class,
                () -> dao.updateTo(Material.class).set("name", "other").eq("id", 7L).uniqueUpdate());
        assertThrows(IncorrectResultSizeDataAccessException.class,
                () -> dao.updateTo(Material.class).set("name", "other").eq("enabled", true).singleUpdate());
        assertEquals(0, jdbc.queryForObject("select count(*) from pg_temp.guide_material where name='other'", Integer.class));
        assertTrue(dao.updateTo(Material.class).set("name", "other").eq("id", 1L).singleUpdate());
        assertEquals("other", jdbc.queryForObject("select name from pg_temp.guide_material where id=1", String.class));
    }

    @Test
    void u09_batchLimitUsesActualRowsAndRollsBackTheWholeBatch() {
        jdbc.update("insert into pg_temp.guide_order(id,tenant,status) select n,'T1','EXPIRED' from generate_series(100,200) n");
        var ids = java.util.stream.LongStream.rangeClosed(100, 200).boxed().toList();
        assertThrows(IllegalArgumentException.class, () -> closeExpired(List.of()));
        assertThrows(IncorrectResultSizeDataAccessException.class, () -> closeExpired(ids));
        assertEquals(101L, dao.selectFrom(Purchase.class).eq("status", "EXPIRED").count());
        assertEquals(100, closeExpired(ids.subList(0, 100)));
        assertEquals(1L, dao.selectFrom(Purchase.class).eq("status", "EXPIRED").count());
    }

    // 4.4 的 limit 不能保证超限整批回滚。先用外层事务给出 6.0 maxAffected 的参考结果。
    private int closeExpired(List<Long> ids) {
        if (ids == null || ids.isEmpty() || ids.stream().anyMatch(java.util.Objects::isNull)) {
            throw new IllegalArgumentException("请选择有效的订单 ID");
        }
        return tx.execute(status -> {
            int rows = dao.updateTo(Purchase.class).set("status", "CLOSED")
                    .eq("status", "EXPIRED").in("id", ids).update();
            if (rows > 100) throw new IncorrectResultSizeDataAccessException(100, rows);
            return rows;
        });
    }

    static class ProductionFilter {
        @In("prodOrg") List<String> organizations = List.of("A");
        @Gte("id") Long firstId = 2L;
        @Lt("id") Long endExclusive = 7L;
    }

    @Test
    void u10_additionalDtoAndPairedCallbackDoNotMutateBaseRequest() {
        var base = new SearchReq();
        var extra = new ProductionFilter();
        assertEquals(List.of(6L), ids(dao.findByQueryObj(Material.class, base, extra)));
        assertEquals(List.of(1L, 2L, 4L, 6L), ids(materials(base).find(Material.class)));

        Consumer<SelectDao<Material>> match = q -> q.or()
                .and().eq("prodOrg", "A").eq("prodUser", "U").end()
                .and().eq("prodOrg", "B").eq("prodUser", "V").end()
                .end();
        var paging = new SimplePaging().setPageSize(2).setRequireTotals(true);
        var page = materials(base, match).findPaging(Material.class, paging);
        assertEquals(3L, page.getTotals());
        assertEquals(List.of(1L, 2L), ids(page.getItems()));
        assertEquals(List.of(4L), ids(materials(base, match)
                .findPaging(Material.class, paging.setPageIndex(2)).getItems()));
        assertEquals(0L, materials(base, extra, match).count());
        assertEquals(List.of(1L, 2L, 4L, 6L), ids(materials(base).find(Material.class)));
    }

    @DaoLogicGroup(name = "search", logicOp = DaoLogicGroup.LogicOp.OR)
    static class TwoInputs {
        @Contains(value = "name", group = "search") String name = "blue";
        @Eq Boolean enabled = true;
        @Eq(value = "code", group = "search") String code = "blue-2";
    }

    static class AdditionalId {
        @Eq(value = "id", group = "search") Long id = 6L;
    }

    @Test
    void u10_rootRestrictsWhileGroupExpands() {
        var req = new TwoInputs();
        assertEquals(List.of(1L, 2L, 4L), ids(materials(req).find(Material.class)));
        assertEquals(0L, materials(req).eq("id", 6L).count());
        assertEquals(List.of(1L, 2L, 4L, 6L), ids(materials(req, new AdditionalId()).find(Material.class)));
        req.name = null;
        assertEquals(List.of(2L), ids(materials(req).find(Material.class)));
        req.code = null;
        assertEquals(6L, materials(req).count());
    }

    @Test
    void u10_pagingAcceptsAdditionalObjectsAndOrderingCallback() {
        Consumer<SelectDao<Material>> order = q -> q.orderByAsc("id");
        var req = new SearchReq();
        var paging = new SimplePaging().setPageSize(2).setRequireTotals(true);
        PagingData<Material> base = dao.findPagingDataByQueryObj(Material.class, req, paging, order);
        assertEquals(4L, base.getTotals());
        assertEquals(List.of(1L, 2L), ids(base.getItems()));
        PagingData<Material> narrowed = dao.findPagingDataByQueryObj(
                Material.class, req, paging, new ProductionFilter(), order);
        assertEquals(1L, narrowed.getTotals());
        assertEquals(List.of(6L), ids(narrowed.getItems()));
    }

    @TargetOption(entityClass = Purchase.class)
    static class ConfirmOrder {
        @Eq(require = true) Long id = 42L;
        @Eq(value = "status", require = true) String expectedStatus = "PENDING";
        @Update(value = "status", require = true) String nextStatus = "PAID";
    }

    static class Confirmation {
        private final SimpleDao dao;
        Confirmation(SimpleDao dao) { this.dao = dao; }

        @Transactional
        public void confirm(int revision, String action) {
            write(revision, action);
        }

        public void write(int revision, String action) {
            Consumer<UpdateDao<Purchase>> extra = q -> q.eq("revision", revision).set("revision", revision + 1);
            dao.uniqueUpdateByQueryObj(new ConfirmOrder(), extra);
            OrderLog log = new OrderLog();
            log.id = 42L;
            log.action = action;
            dao.create(log);
        }
    }

    private void pendingOrder() {
        jdbc.update("insert into pg_temp.guide_order(id,tenant,status,revision) values (42,'T1','PENDING',7)");
    }

    private void assertState(String state, int revision, int logCount) {
        tx.executeWithoutResult(status -> {
            assertEquals(state, jdbc.queryForObject("select status from pg_temp.guide_order where id=42", String.class));
            assertEquals(revision, jdbc.queryForObject("select revision from pg_temp.guide_order where id=42", Integer.class));
            assertEquals(logCount, jdbc.queryForObject("select count(*) from pg_temp.guide_log", Integer.class));
        });
    }

    @Test
    void u11_declarativeTransactionCommitsOnceAndRejectsStaleRevision() {
        pendingOrder();
        assertThrows(IncorrectResultSizeDataAccessException.class, () -> confirmation.confirm(6, "CONFIRMED"));
        assertState("PENDING", 7, 0);
        confirmation.confirm(7, "CONFIRMED");
        assertState("PAID", 8, 1);
        assertThrows(IncorrectResultSizeDataAccessException.class, () -> confirmation.confirm(7, "CONFIRMED"));
        assertState("PAID", 8, 1);
    }

    @Test
    void u11_programmaticTransactionRespectsRollbackOnlyAndCommit() {
        pendingOrder();
        tx.executeWithoutResult(status -> {
            confirmation.write(7, "CONFIRMED");
            status.setRollbackOnly();
        });
        assertState("PENDING", 7, 0);
        tx.executeWithoutResult(status -> confirmation.write(7, "CONFIRMED"));
        assertState("PAID", 8, 1);
    }

    @Test
    void u11_failedLogInsertRollsBackBothTransactionStyles() {
        pendingOrder();
        // 日志 action 有数据库非空约束。提交时失败，必须连同订单修改一起回滚。
        assertLogConstraintFails(() -> confirmation.confirm(7, null));
        assertState("PENDING", 7, 0);
        assertLogConstraintFails(() -> tx.executeWithoutResult(status -> confirmation.write(7, null)));
        assertState("PENDING", 7, 0);
    }

    private static void assertLogConstraintFails(org.junit.jupiter.api.function.Executable operation) {
        Throwable cause = assertThrows(RuntimeException.class, operation);
        while (cause.getCause() != null) cause = cause.getCause();
        assertEquals("23502", assertInstanceOf(java.sql.SQLException.class, cause).getSQLState());
    }

    @TargetOption(entityClass = Purchase.class)
    static class DeleteDraft {
        @Eq(require = true) Long id;
    }

    @Test
    void u11_deleteRequiresBothIdAndDraftStatus() {
        pendingOrder();
        var req = new DeleteDraft();
        Consumer<DeleteDao<Purchase>> onlyDrafts = q -> q.eq("status", "DRAFT");
        assertThrows(com.levin.commons.dao.exception.StatementBuildException.class,
                () -> dao.singleDeleteByQueryObj(req, onlyDrafts));
        req.id = 42L;
        assertFalse(dao.singleDeleteByQueryObj(req, onlyDrafts));
        jdbc.update("update pg_temp.guide_order set status='DRAFT' where id=42");
        assertLogConstraintFails(() -> tx.executeWithoutResult(status -> {
            assertTrue(dao.singleDeleteByQueryObj(req, onlyDrafts));
            var invalidLog = new OrderLog();
            invalidLog.id = 42L;
            dao.create(invalidLog);
        }));
        assertState("DRAFT", 7, 0);
        assertTrue(dao.singleDeleteByQueryObj(req, onlyDrafts));
        assertEquals(0, jdbc.queryForObject("select count(*) from pg_temp.guide_order where id=42", Integer.class));
    }
}
