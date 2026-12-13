package com.levin.commons.dao.util;

import com.levin.commons.dao.annotation.C;
import com.levin.commons.dao.annotation.Op;
import com.levin.commons.dao.annotation.E_Func;
import com.levin.commons.dao.annotation.Func;
import com.levin.commons.dao.annotation.misc.Case;
import com.levin.commons.dao.annotation.misc.E_Case;
import com.levin.commons.dao.annotation.misc.E_Case_When;
import com.levin.commons.dao.exception.StatementBuildException;
import com.levin.commons.dao.support.JsonExprSupport;
import com.levin.commons.dao.support.ValueHolder;
import com.levin.commons.utils.ClassUtils;
import com.levin.commons.utils.MapUtils;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExprUtilsTest {

    @Test
    void sameExpressionReadsCurrentRootTypeAndVariables() {
        record Code(String value) {}
        record NumberCode(int value) {}
        String expression = "#prefix + #root.value()";
        for (int i = 0; i < 256; i++) {
            Object root = i % 2 == 0 ? new Code("A") : new NumberCode(9);
            String prefix = i + "-";
            assertEquals(prefix + (i % 2 == 0 ? "A" : "9"),
                    ExprUtils.evalSpEL(root, expression, java.util.List.of(Map.of("prefix", prefix))));
        }
    }

    @Test
    void restrictedScopeIgnoresAmbientDaoContextsAndProtectsFunctions() {
        String key = "strict_scope_test_secret";
        Map<String, Object> global = com.levin.commons.dao.DaoContext.globalContext.getAll(false);
        Map<String, Object> thread = com.levin.commons.dao.DaoContext.threadContext.getAll(false);
        boolean hadGlobal = global.containsKey(key), hadThread = thread.containsKey(key);
        Object previousGlobal = global.get(key), previousThread = thread.get(key);
        try {
            global.put(key, "global-secret"); thread.put(key, "thread-secret");
            assertEquals("thread-secret", ExprUtils.evalSpEL(null, "#" + key, null));
            com.levin.commons.utils.ExpressionUtils.withRestrictedVariableResolvers(java.util.List.of(), () -> {
                org.junit.jupiter.api.Assertions.assertNull(ExprUtils.evalSpEL(null, "#" + key, null));
                assertEquals("local", ExprUtils.evalSpEL(null, "#local", java.util.List.of(Map.of("local", "local"))));
                assertEquals(Boolean.TRUE, ExprUtils.evalSpEL(null, "#isEmpty(#x)", java.util.List.of(Map.of("isEmpty", "poison", "x", java.util.List.of()))));
                return null;
            });
            assertEquals("thread-secret", ExprUtils.evalSpEL(null, "#" + key, null));
        } finally {
            if (hadGlobal) global.put(key, previousGlobal); else global.remove(key);
            if (hadThread) thread.put(key, previousThread); else thread.remove(key);
        }
    }

    private C newCTestAnnotation(Op op, String value, String domain, String jsonPath) {
        return (C) ClassUtils.newAnnotation(C.class, null, MapUtils
                .put("op", (Object) op)
                .put("value", value)
                .put("domain", domain)
                .put("jsonPath", jsonPath)
                .put("incrementMode", false)
                .put("isAddAliasPrefixForValue", true)
                .put("having", false)
                .put("not", false)
                .put("require", false)
                .put("condition", C.VALUE_NOT_EMPTY)
                .put("filterNullValue", true)
                .put("fieldCases", new Case[0])
                .put("paramCases", new Case[0])
                .put("fieldFuncs", new Func[0])
                .put("paramFuncs", new Func[0])
                .put("surroundPrefix", "")
                .put("surroundSuffix", "")
                .put("paramExpr", "")
                .put("patterns", new String[0])
                .put("paramDelimiter", "")
                .build(), false);
    }

    @Test
    void genCaseExpr() {


        Map<String, Object> caseMap = MapUtils
                .put(E_Case.column, (Object) "column_name")
                .put(E_Case.condition, "")
                .put(E_Case.elseExpr, C.BLANK_VALUE)
                .build();


        Map<String, Object> whenMap = MapUtils
                .put(E_Case_When.whenExpr, (Object) "'A'")
                .put(E_Case_When.thenExpr, (Object) "1")
                .build();

        Case.When when1 = (Case.When) ClassUtils.newAnnotation(Case.When.class, null, whenMap, false);

        whenMap.put(E_Case_When.whenExpr, "'B'");
        Case.When when2 = (Case.When) ClassUtils.newAnnotation(Case.When.class, null, whenMap, false);

        whenMap.put(E_Case_When.whenExpr, "'C'");
        Case.When when3 = (Case.When) ClassUtils.newAnnotation(Case.When.class, null, whenMap, false);

        Case.When[] whenOptions = {when1, when2, when3};


        caseMap.put(E_Case.whenOptions, whenOptions);

        Case aCase = (Case) ClassUtils.newAnnotation(Case.class, null, caseMap, false);


        String initExpr = ExprUtils.genCaseExpr(null, null, null, "initExpr", aCase);

        caseMap.put(E_Case.column, "");

        aCase = (Case) ClassUtils.newAnnotation(Case.class, null, caseMap, false);

        initExpr = ExprUtils.genCaseExpr(null, null, c -> true, "initExpr", aCase);

        System.out.println(initExpr);

    }

    @Test
    void funcExpr() {

        Map<String, Object> value = MapUtils
                .put(E_Func.value, (Object) "Fun1")
                .put(E_Func.prefix, "( ")
                .put(E_Func.params, new String[]{C.ORIGIN_EXPR, "param2"})
                .put(E_Func.paramDelimiter, ",")
                .put(E_Func.suffix, " )")
                .build();

        Func func1 = (Func) ClassUtils.newAnnotation(Func.class, null, value, false);

        value.put(E_Func.value, "Fun2");

        Func func2 = (Func) ClassUtils.newAnnotation(Func.class, null, value, false);

        value.put(E_Func.value, "Fun3");
        //  value.put(E_Func.params, new String[]{"param1", "param2"});
        Func func3 = (Func) ClassUtils.newAnnotation(Func.class, null, value, false);

        value.put(E_Func.value, "Fun4");
        value.put(E_Func.params, new String[]{C.ORIGIN_EXPR});
        Func func4 = (Func) ClassUtils.newAnnotation(Func.class, null, value, false);

        String funcExpr = ExprUtils.genFuncExpr(null, " time ", func1, func2, func3, func4);

        System.out.println(funcExpr);

    }

    @Test
    void replace() {


        String txt = "select * from ${table} t where t.name = :?  and t.age > :age  and t.sex = ${:sex} and t.desc like ${likeDesc}";


        txt = ExprUtils.replace(txt, Arrays.asList(MapUtils.put("table", "person").put("likeDesc", "'%it'").build()));


        System.out.println(txt);


    }

    @Test
    void genExprShouldUseJsonValueForEq() {

        C c = newCTestAnnotation(Op.Eq, "ext", "u", "$.profile.name");

        String expr = ExprUtils.genExpr(c, "ext", false, String.class,
                new ValueHolder<>(null, "ext", "tom"),
                ":?",
                ignore -> true,
                domain -> domain,
                (domain, column) -> domain + "." + column,
                holder -> "",
                new ArrayList<>());

        assertTrue(expr.contains("json_value"), "Eq 的 JSON 路径应转换为 Hibernate 标准 json_value");
        assertTrue(expr.contains("$.profile.name"), "Eq 的 JSON 路径应出现在表达式中");
    }

    @Test
    void jsonExprSupportShouldRenderHibernate7JsonFunctions() {

        assertEquals("json_object('name' value u.name)",
                JsonExprSupport.jsonObjectExpr(JsonExprSupport.jsonObjectEntryExpr("'name'", "u.name")));
        assertEquals("json_array(:?,:?)", JsonExprSupport.jsonArrayExpr(":?", ":?"));
        assertEquals("json_value(cast(u.ext as json), '$.name' returning String null on error)",
                JsonExprSupport.jsonValueExpr("u.ext", "$.name", "returning String", "null on error"));
        assertEquals("json_query(cast(u.ext as json), '$.items' with wrapper)",
                JsonExprSupport.jsonQueryExpr("u.ext", "$.items", "with wrapper"));
        assertEquals("json_exists(cast(u.ext as json), '$.items[0]' false on error)",
                JsonExprSupport.jsonExistsExpr("u.ext", "$.items[0]", "false on error"));
        assertEquals("json_set(u.ext, '$.name', :?)", JsonExprSupport.jsonSetExpr("u.ext", "$.name", ":?"));
        assertEquals("json_remove(u.ext, '$.name', '$.age')", JsonExprSupport.jsonRemoveExpr("u.ext", "$.name", "$.age"));
        assertEquals("json_replace(u.ext, '$.name', :?)", JsonExprSupport.jsonReplaceExpr("u.ext", "$.name", ":?"));
        assertEquals("json_insert(u.ext, '$.name', :?)", JsonExprSupport.jsonInsertExpr("u.ext", "$.name", ":?"));
        assertEquals("json_mergepatch(u.ext, :?)", JsonExprSupport.jsonMergepatchExpr("u.ext", ":?"));
        assertEquals("json_arrayagg(u.name order by u.name)", JsonExprSupport.jsonArrayAggExpr("u.name", "order by u.name"));
        assertEquals("json_objectagg(u.id value u.name)", JsonExprSupport.jsonObjectAggExpr("u.id", "u.name"));
        assertEquals("json_array_append(u.roles , '$' , :?)", JsonExprSupport.jsonArrayAppendExpr("u.roles", "$", ":?"));
        assertEquals("json_array_insert(u.roles, '$[0]', :?)", JsonExprSupport.jsonArrayInsertExpr("u.roles", "$[0]", ":?"));
        assertEquals("json_table(u.ext, '$.items[*]' columns(itemId varchar(64) path '$.id'))",
                JsonExprSupport.jsonTableExpr("u.ext", "$.items[*]", "columns(itemId varchar(64) path '$.id')"));
        assertEquals("json_custom(u.ext, :?)", JsonExprSupport.jsonFunctionExpr("json_custom", "u.ext", ":?"));
    }

    @Test
    void genExprShouldUseJsonQueryForWildcardContains() {

        C c = newCTestAnnotation(Op.Contains, "ext", "u", "$.items[*].sku");

        String expr = ExprUtils.genExpr(c, "ext", false, String.class,
                new ValueHolder<>(null, "ext", "sku-1"),
                ":?",
                ignore -> true,
                domain -> domain,
                (domain, column) -> domain + "." + column,
                holder -> "",
                new ArrayList<>());

        assertTrue(expr.contains("json_exists"), "wildcard JSON 数组包含应转换为 Hibernate 标准 json_exists");
        assertTrue(expr.contains("passing :? as value"), "wildcard JSON 数组包含应通过 JSON path 变量传入元素值");
        assertTrue(expr.contains("$.items[*].sku"), "wildcard JSON 路径应出现在表达式中");
    }

    @Test
    void genExprShouldUseJsonQueryForWildcardSelect() {

        C c = newCTestAnnotation(Op.Select, "ext", "u", "$.items[*].sku");

        String expr = ExprUtils.genExpr(c, "ext", false, String.class,
                new ValueHolder<>(null, "ext", null),
                ":?",
                ignore -> true,
                domain -> domain,
                (domain, column) -> domain + "." + column,
                holder -> "",
                new ArrayList<>());

        assertTrue(expr.contains("json_query"), "Select 的 wildcard JSON 路径应转换为 Hibernate 标准 json_query");
    }

    @Test
    void genExprShouldUseSelectableJsonExprForSelect() {

        C c = newCTestAnnotation(Op.Select, "roleList", "u", "$");

        String expr = ExprUtils.genExpr(c, "roleList", false, String.class,
                new ValueHolder<>(null, "roleList", null),
                ":?",
                ignore -> true,
                domain -> domain,
                (domain, column) -> domain + "." + column,
                holder -> "",
                new ArrayList<>());

        assertTrue(expr.contains("COALESCE(cast(json_query"), "非 wildcard 的 Select 应同时兼容 JSON 对象/数组和标量提取");
        assertTrue(expr.contains("json_value"), "非 wildcard 的 Select 应包含 json_value 兜底");
    }

    @Test
    void genExprShouldUseJsonSetForUpdate() {

        C c = newCTestAnnotation(Op.Update, "ext", "u", "$.profile.name");

        String expr = ExprUtils.genExpr(c, "ext", false, String.class,
                new ValueHolder<>(null, "ext", "tom"),
                ":?",
                ignore -> true,
                domain -> domain,
                (domain, column) -> domain + "." + column,
                holder -> "",
                new ArrayList<>());

        assertTrue(expr.contains("json_set"), "Update 的 JSON 路径应转换为 Hibernate 标准 json_set");
        assertTrue(expr.startsWith("u.ext ="), "Update 仍应以原 JSON 列作为赋值左值");
    }

    @Test
    void genExprShouldUseJsonExistsForExists() {

        C c = newCTestAnnotation(Op.Exists, "logs", "u", "$[0].logText");

        String expr = ExprUtils.genExpr(c, "logs", false, String.class,
                new ValueHolder<>(null, "logs", Boolean.TRUE),
                ":?",
                ignore -> true,
                domain -> domain,
                (domain, column) -> domain + "." + column,
                holder -> "",
                new ArrayList<>());

        assertTrue(expr.contains("json_exists"), "Exists 的 JSON 路径应转换为 Hibernate 标准 json_exists");
        assertTrue(!expr.contains("EXISTS ("), "JSON 路径 Exists 不应继续生成子查询 EXISTS 语法");
    }

    @Test
    void genExprShouldRejectWildcardForUpdate() {

        C c = newCTestAnnotation(Op.Update, "logs", "u", "$[*].logText");

        assertThrows(StatementBuildException.class, () -> ExprUtils.genExpr(c, "logs", false, String.class,
                new ValueHolder<>(null, "logs", "test"),
                ":?",
                ignore -> true,
                domain -> domain,
                (domain, column) -> domain + "." + column,
                holder -> "",
                new ArrayList<>()));
    }

    @Test
    void genExprShouldRejectWildcardForStats() {

        C c = newCTestAnnotation(Op.Sum, "logs", "u", "$[*].score");

        assertThrows(StatementBuildException.class, () -> ExprUtils.genExpr(c, "logs", false, String.class,
                new ValueHolder<>(null, "logs", null),
                ":?",
                ignore -> true,
                domain -> domain,
                (domain, column) -> domain + "." + column,
                holder -> "",
                new ArrayList<>()));
    }
}
