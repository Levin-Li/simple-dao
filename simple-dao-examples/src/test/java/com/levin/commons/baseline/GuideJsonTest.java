package com.levin.commons.baseline;

import com.levin.commons.dao.TargetOption;
import com.levin.commons.dao.annotation.Eq;
import com.levin.commons.dao.annotation.select.Select;
import com.levin.commons.dao.annotation.stat.*;
import com.levin.commons.dao.annotation.update.Update;
import com.levin.commons.dao.exception.StatementBuildException;
import com.levin.commons.dao.support.SimplePaging;
import lombok.Data;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** U16～U18：按 PostgreSQL 实际保存的类型和结果断言，包含不可见的同值数据。 */
class GuideJsonTest extends GuideDatabase {
    @BeforeEach
    void seedProfiles() {
        jdbc.update("""
                update pg_temp.guide_material set profile = case
                  when id in (1,7) then '{"city":"广州","score":12.5,"active":true,"tags":["VIP","A"],"note":null}'::jsonb
                  when id=2 then '{"city":"广州","score":7.5,"active":false,"tags":["VIP_PLUS"]}'::jsonb
                  when id=3 then '{"city":"上海","score":30,"active":true,"tags":["VIP"]}'::jsonb
                  when id=4 then '{"city":"上海","tags":[]}'::jsonb
                  when id=5 then '{"score":"12.5","active":"true"}'::jsonb
                  when id=6 then '{}'::jsonb
                  else null end
                """);
    }

    static class Search {
        @Eq(value = "profile", jsonPath = "$.city") String city = "广州";
        @Eq(value = "profile", jsonPath = "$.tags[*]") String tag = "VIP";
    }

    @Test
    void u16_annotationsAndBuilderMatchWholeElements() {
        var req = new Search();
        var annotated = dao.selectFrom(Material.class, "m").appendByQueryObj(req);
        assertEquals(1L, annotated.count());
        assertEquals(1L, annotated.findUnique(Material.class).id);
        var fluent = dao.selectFrom(Material.class, "m")
                .jsonEq("profile", "$.city", req.city).jsonContains("profile", "$.tags[*]", req.tag);
        assertEquals(1L, fluent.findUnique(Material.class).id);
        assertEquals(2L, dao.selectFrom(Material.class).jsonContains("profile", "$.tags[*]", "VIP").count());
    }

    @Test
    void u16_numericAndBooleanFiltersPreserveTypes() {
        assertEquals(1L, dao.selectFrom(Material.class).jsonEq("profile", "$.score", new BigDecimal("12.5")).count());
        assertEquals(1L, dao.selectFrom(Material.class).jsonEq("profile", "$.score", "12.5").count());
        assertEquals(2L, dao.selectFrom(Material.class).jsonEq("profile", "$.active", true).count());
        assertEquals(1L, dao.selectFrom(Material.class).jsonEq("profile", "$.active", "true").count());
        assertEquals(3L, dao.selectFrom(Material.class).jsonGt("profile", "$.score", 20).findUnique(Material.class).id);
    }

    @Data
    static class CityRow {
        @Select("id") Long id;
        @Select(value = "profile", jsonPath = "$.city") String city;
    }

    @Test
    void u16_genericProjectionRetainsObjectsAndArrays() {
        var profile = dao.selectFrom(Material.class, "m").eq("id", 1L)
                .jsonSelect("profile", "$", "document").findUnique(String.class);
        assertEquals("广州", com.alibaba.fastjson2.JSON.parseObject(profile).getString("city"));
        var tags = dao.selectFrom(Material.class, "m").eq("id", 1L)
                .jsonSelect("profile", "$.tags", "tags").findUnique(String.class);
        assertEquals(List.of("VIP", "A"), com.alibaba.fastjson2.JSON.parseArray(tags, String.class));
    }

    @Test
    void u16_pathProjectionAndPagination() {
        var page = dao.selectFrom(Material.class, "m").jsonExists("profile", "$.city")
                .orderByAsc("id").findPaging(CityRow.class, new SimplePaging().setPageSize(2)
                        .setPageIndex(2).setRequireTotals(true));
        assertEquals(4L, page.getTotals());
        assertEquals(List.of(3L, 4L), page.getItems().stream().map(CityRow::getId).toList());
        assertEquals(List.of("上海", "上海"), page.getItems().stream().map(CityRow::getCity).toList());
    }

    @Data
    static class CityStats {
        @GroupBy(value = "profile", jsonPath = "$.city") String city;
        @Count Long rowsInCity;
        @Count(value = "profile", jsonPath = "$.score") Long scored;
        @Sum(value = "profile", jsonPath = "$.score") BigDecimal total;
        @Avg(value = "profile", jsonPath = "$.score") Double average;
        @Min(value = "profile", jsonPath = "$.score") BigDecimal minimum;
        @Max(value = "profile", jsonPath = "$.score") BigDecimal maximum;
    }

    @Test
    void u17_decimalPlacesSurviveAggregationAndMixedProjection() {
        jdbc.update("update pg_temp.guide_material set profile='{\"city\":\"广州\",\"score\":12.3456}' where id=1");
        var query = dao.selectFrom(Material.class, "m").appendByQueryObj(new CityStats())
                .selectByStatement("max(m.id) as lastId").jsonEq("profile", "$.city", "广州");
        Map<?, ?> row = query.findUnique(Map.class);
        assertEquals(2L, row.get("lastId"));
        assertEquals(0, new BigDecimal("19.8456").compareTo((BigDecimal) row.get("total")), row.toString());
        assertEquals(9.9228, ((Number) row.get("average")).doubleValue(), 0.0000001);
    }

    @Test
    void u17_groupByCityAndAggregateNumbers() {
        var query = dao.selectFrom(Material.class, "m").appendByQueryObj(new CityStats())
                .jsonExists("profile", "$.city");
        var page = query.findPaging(CityStats.class, new SimplePaging().setRequireTotals(true));
        assertEquals(2L, page.getTotals());
        var byCity = page.getItems().stream().collect(java.util.stream.Collectors.toMap(CityStats::getCity, r -> r));
        var gz = byCity.get("广州");
        var sh = byCity.get("上海");
        assertEquals(2L, gz.rowsInCity);
        assertEquals(2L, gz.scored);
        assertEquals(0, gz.total.compareTo(new BigDecimal("20.0")));
        assertEquals(10.0, gz.average);
        assertEquals(0, gz.minimum.compareTo(new BigDecimal("7.5")));
        assertEquals(0, gz.maximum.compareTo(new BigDecimal("12.5")));
        assertEquals(2L, sh.rowsInCity);
        assertEquals(1L, sh.scored);
        assertEquals(0, sh.total.compareTo(BigDecimal.valueOf(30)));
        assertEquals(30.0, sh.average);
    }

    @TargetOption(entityClass = Material.class, alias = "m")
    static class Patch {
        @Eq(require = true) Long id = 1L;
        @Update(value = "profile", jsonPath = "$.city") String city;
        @Update(value = "profile", jsonPath = "$.active") Boolean active = false;
        @Update(value = "profile", jsonPath = "$.score") BigDecimal score = new BigDecimal("8.25");
    }

    @Test
    void u18_annotatedScalarsStayTypedAndKeepSiblings() {
        var req = new Patch();
        req.city = "O'Neil \"东\"";
        dao.uniqueUpdateByQueryObj(req);
        assertTrue(jdbc.queryForObject("""
                select profile ->> 'city' = ? and profile -> 'active' = 'false'::jsonb
                 and profile -> 'score' = '8.25'::jsonb and profile -> 'tags' = '["VIP","A"]'::jsonb
                 and profile -> 'note' = 'null'::jsonb from pg_temp.guide_material where id=1
                """, Boolean.class, req.city));
        for (String text : List.of("null", "123", "true", "{\"k\":1}")) {
            req.city = text;
            dao.uniqueUpdateByQueryObj(req);
            assertTrue(jdbc.queryForObject("""
                    select jsonb_typeof(profile -> 'city') = 'string' and profile ->> 'city' = ?
                    from pg_temp.guide_material where id=1
                    """, Boolean.class, text));
        }
    }

    @Test
    void u18_missingJsonNullEmptyContainersAndSqlNullAreDistinct() {
        assertEquals(1L, dao.selectFrom(Material.class).jsonExists("profile", "$.note").count());
        dao.updateTo(Material.class).jsonSet("profile", "$.note", null)
                .jsonSet("profile", "$.tags", List.of()).jsonSet("profile", "$.settings", Map.of())
                .eq("id", 6L).uniqueUpdate();
        assertTrue(jdbc.queryForObject("""
                select profile = '{"note":null,"tags":[],"settings":{}}'::jsonb
                from pg_temp.guide_material where id=6
                """, Boolean.class));
        dao.updateTo(Material.class).jsonRemove("profile", "$.note").eq("id", 6L).uniqueUpdate();
        assertEquals(1L, dao.selectFrom(Material.class).eq("id", 6L).jsonNotExists("profile", "$.note").count());
        dao.updateTo(Material.class).setNull("profile").eq("id", 6L).uniqueUpdate();
        assertEquals(2, jdbc.queryForObject("select count(*) from pg_temp.guide_material where profile is null", Integer.class));
    }

    @Test
    void u18_staleVersionCannotAppendAnEventOrChangeAmount() {
        var change = new GuideAdvancedBaselineTest.AdjustAmount(1L, 7, "5.25");
        for (int attempt = 1; attempt <= 2; attempt++) {
            int changed = dao.updateTo(Purchase.class, "o").appendByQueryObj(change)
                    .jsonArrayAppend("events", Map.of("attempt", attempt)).update();
            assertEquals(attempt == 1 ? 1 : 0, changed);
        }
        assertTrue(jdbc.queryForObject("""
                select amount=25.25 and revision=8 and events='[{"attempt":1}]'::jsonb
                from pg_temp.guide_order where id=1
                """, Boolean.class));
    }

    @Test
    void u18_rejectMultiValueMutationBeforeExecution() {
        assertThrows(StatementBuildException.class, () -> dao.updateTo(Material.class)
                .jsonSet("profile", "$.tags[*]", "x"));
    }
}
