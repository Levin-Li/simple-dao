package com.levin.commons.dao.util;

import cn.hutool.core.date.DateUtil;
import cn.hutool.core.lang.Assert;
import com.levin.commons.dao.DaoContext;
import com.levin.commons.dao.EntityClassSupplier;
import com.levin.commons.dao.JoinOption;
import com.levin.commons.dao.MiniDao;
import com.levin.commons.dao.exception.StatementBuildException;
import com.levin.commons.dao.annotation.C;
import com.levin.commons.dao.annotation.Func;
import com.levin.commons.dao.annotation.Op;
import com.levin.commons.dao.annotation.misc.Case;
import com.levin.commons.dao.annotation.misc.Fetch;
import com.levin.commons.dao.support.JsonExprSupport;
import com.levin.commons.dao.support.JsonPathSpec;
import com.levin.commons.dao.support.SelectDaoImpl;
import com.levin.commons.dao.support.ValueHolder;
import com.levin.commons.service.support.SpringContextHolder;
import com.levin.commons.utils.ExpressionUtils;
import lombok.SneakyThrows;
import org.springframework.beans.BeanUtils;
import org.springframework.context.expression.BeanFactoryResolver;
import org.springframework.core.ResolvableType;
import org.springframework.expression.Expression;
import org.springframework.expression.spel.SpelCompilerMode;
import org.springframework.expression.spel.SpelParserConfiguration;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.lang.Nullable;
import org.springframework.util.ConcurrentLruCache;
import org.springframework.util.ClassUtils;
import org.springframework.util.ReflectionUtils;
import org.springframework.util.StringUtils;

import jakarta.persistence.Entity;
import jakarta.persistence.MappedSuperclass;
import jakarta.validation.constraints.NotNull;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.Temporal;
import java.time.temporal.TemporalAccessor;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.levin.commons.dao.util.QueryAnnotationUtil.flattenParams;
import static com.levin.commons.dao.util.QueryAnnotationUtil.getEntityClassByTableName;
import static org.springframework.util.StringUtils.hasText;
import static org.springframework.util.StringUtils.trimWhitespace;

public abstract class ExprUtils {

    //占位参数匹配样式：${:paramName}
    public static final Pattern jpaNamedParamStylePattern = Pattern.compile("(\\$\\{\\s*:\\s*([\\w._]+)\\s*\\})");

    //字段替换匹配样式：F$:columnName
    public static final Pattern fieldVarStylePattern = Pattern.compile("(F\\$:([\\w._]+))");
    public static final Pattern fieldVarStylePattern2 = Pattern.compile("([\\s\\(\\)]+)(([\\w._]+)\\.F\\$:([\\w._]+))");

    //表名替换匹配样式：E$:entityName
    public static final Pattern entityVarStylePattern = Pattern.compile("(E\\$:([\\w._]+))");

    //直接替换匹配样式：${paramName}
    public static final Pattern groovyVarStylePattern = Pattern.compile("(\\$\\{\\s*\\s*([\\w._]+)\\s*\\})");

    //替换变量
    //SQL查询占位参数匹配样式：${:paramName} ，如  t.score +  ${:val}  --> t.score +  :?
    //文本替换匹配样式：${paramName}  ，       如 t.score +  ${val}  --> t.score + 10

    /**
     * 关联字段缓存
     */
    private static final Map<String, List<String>> refCache = new ConcurrentHashMap<>();

    // 仅复用解析结果，变量、根对象、函数及 BeanResolver 仍由每次求值的上下文提供。
    // 同一文本可能对应不同 DTO 类型，避免编译器按首次调用的类型固定访问路径。
    private static final SpelExpressionParser SPEL_PARSER =
            new SpelExpressionParser(new SpelParserConfiguration(SpelCompilerMode.OFF, null));
    private static final ConcurrentLruCache<String, Expression> SPEL_EXPRESSIONS =
            new ConcurrentLruCache<>(512, SPEL_PARSER::parseExpression);

    /**
     * 核心方法 生成语句，并返回参数
     *
     * @param c
     * @param name
     * @param isSubQuery
     * @param expectType
     * @param holder
     * @param paramPlaceholder
     * @param subQueryBuilder
     * @param contexts         注意，越后面，优先级越高，要可以修改的 List 对象
     * @return
     */
    public static String genExpr(C c, String name,
                                 boolean isSubQuery, Class<?> expectType,
                                 ValueHolder holder, String paramPlaceholder,
                                 Function<String, Object> ctxEvalFunc,
                                 @NotNull Function<String, String> domainFunc,
                                 @NotNull BiFunction<String, String, String> aroundColumnPrefixFunc,
                                 Function<ValueHolder, String> subQueryBuilder,
                                 List<Map<String, ? extends Object>> contexts) {

        return genExpr(c, name, isSubQuery, expectType, holder, paramPlaceholder, ctxEvalFunc,
                domainFunc, aroundColumnPrefixFunc, subQueryBuilder, contexts, "");
    }

    /** 统计注解在字段转换后、聚合前应用独立的 CASE WHEN 条件。 */
    public static String genExpr(C c, String name,
                                 boolean isSubQuery, Class<?> expectType,
                                 ValueHolder holder, String paramPlaceholder,
                                 Function<String, Object> ctxEvalFunc,
                                 @NotNull Function<String, String> domainFunc,
                                 @NotNull BiFunction<String, String, String> aroundColumnPrefixFunc,
                                 Function<ValueHolder, String> subQueryBuilder,
                                 List<Map<String, ? extends Object>> contexts, String whenExpr) {

        final String domain = domainFunc != null ? domainFunc.apply(c.domain()) : c.domain();

        //是否字段表达式使用字段值
        final boolean isFieldExprUseFieldValue = C.FIELD_VALUE.equals(name);

        String fieldExpr = name;

        if (C.BLANK_VALUE.equals(name)) {
            fieldExpr = name = "";
        } else if (c.isAddAliasPrefixForValue()) {
            fieldExpr = aroundColumnPrefixFunc.apply(domain, name);
        }

        String rawFieldExpr = fieldExpr;

        //优先使用 fieldExpr

        // 表达式生成原理： 字段表达式（fieldExpr）  + 操作符 （op） +  参数表达式（c.paramExpr()） ---> 对应的变量
        // 如  a.name || b.name || ${:cname}   = （等于操作） ${:v}    参数Map： { cname:'lily' , v:info}

        Op op = c.op();

        if (op == null) {
            //默认用等于
            op = Op.Eq;
        }

        if (op == Op.None) {
            holder.value = Collections.emptyList();
            return "";
        }

        //如果只有一个元素的数组
        holder.value = tryGetFirstElementIfOnlyOne(holder.value);

        final boolean isExistsOp = Op.Exists.equals(op) || Op.NotExists.equals(op);

        final boolean isNotOp = Op.Not.name().equals(op.name());


        final boolean isFieldExpand = op.isNeedFieldExpr() && op.isAllowFieldExprExpand();

        if (isFieldExpand) {

            //如果使用字段值
            if (!isSubQuery
                    && isFieldExprUseFieldValue
                    && isNotEmpty(holder.value)) {
                // 是否字段表达式使用字段值
                fieldExpr = expandExpr(", ", holder.value, fieldExpr);
            }

            //如果字段表达式中有CASE 函数
            fieldExpr = genCaseExpr(domain, aroundColumnPrefixFunc, ctxEvalFunc, fieldExpr, c.fieldCases());

            //如果字段表达式中有函数，用函数包围
            fieldExpr = genFuncExpr(ctxEvalFunc, fieldExpr, c.fieldFuncs());
        }

        String jsonArrayContainsFieldExpr = null;

        if (hasText(c.jsonPath()) && hasText(fieldExpr)) {
            JsonPathSpec jsonPathSpec = JsonPathSpec.parse(c.jsonPath());
            boolean incrementUpdate = Op.Update.equals(op) && c.incrementMode();
            validateJsonPathUsage(op, jsonPathSpec, incrementUpdate);

            if (incrementUpdate) {
                // 增量更新需要保留原字段表达式，由 UpdateDaoImpl 生成 json_array_append。
            } else if (Op.Exists.equals(op) || Op.NotExists.equals(op)) {
                String jsonExistsExpr = JsonExprSupport.jsonExistsExpr(rawFieldExpr, jsonPathSpec.getRawPath());
                String ql = c.surroundPrefix() + " "
                        + (Op.NotExists.equals(op) ? "Not " : "")
                        + jsonExistsExpr
                        + " " + c.surroundSuffix();
                holder.value = Collections.emptyList();
                return surroundNotExpr(c, replace(ql, contexts, true,
                        column -> aroundColumnPrefixFunc.apply(domain, column), null).trim());
            }

            if (!incrementUpdate) {
                if (jsonPathSpec.isWildcard()) {
                    if (Op.Contains.equals(op) || Op.NotContains.equals(op) || Op.Eq.equals(op)) {
                        // 数组通配路径的相等表示任一元素精确相等，不能把多值 JSON 结果作为标量比较。
                        jsonArrayContainsFieldExpr = fieldExpr;
                    } else {
                        fieldExpr = JsonExprSupport.jsonQueryExpr(fieldExpr, jsonPathSpec.getRawPath());
                        if (isJsonTextMatchOp(op)) {
                            fieldExpr = JsonExprSupport.jsonTextExpr(fieldExpr);
                        }
                    }
                } else if (Op.Select.equals(op)) {
                    fieldExpr = JsonExprSupport.jsonSelectableExpr(fieldExpr, jsonPathSpec.getRawPath());
                } else if (op == Op.Sum || op == Op.Avg
                        || ((op == Op.Min || op == Op.Max) && expectType != null
                        && Number.class.isAssignableFrom(ClassUtils.resolvePrimitiveIfNecessary(expectType)))) {
                    // Hibernate 默认 BigDecimal 映射可能在聚合前就把每一行舍入到两位。
                    fieldExpr = JsonExprSupport.jsonValueExpr(fieldExpr, jsonPathSpec.getRawPath(), "returning BigDecimal(38,12)");
                } else if (op == Op.Count) {
                    String json = JsonExprSupport.jsonQueryExpr(fieldExpr, jsonPathSpec.getRawPath());
                    fieldExpr = "nullif(" + JsonExprSupport.jsonTextExpr(json) + ", 'null')";
                } else {
                    fieldExpr = JsonExprSupport.jsonValueExpr(fieldExpr, jsonPathSpec.getRawPath());
                }
            }
        }


        if (hasText(whenExpr)) {
            String otherwise = switch (op) {
                case Sum -> "0";
                case Count, Avg, Min, Max -> "NULL";
                default -> throw new StatementBuildException("whenExpr 不支持操作 " + op);
            };
            String operand = op == Op.Count && "*".equals(fieldExpr) ? "1" : fieldExpr;
            fieldExpr = "CASE WHEN " + whenExpr.trim() + " THEN " + operand + " ELSE " + otherwise + " END";
        }

        String paramExpr = "";

        boolean hasDynamicExpr = op.isNeedParamExpr();

        //如果是 Not 操作

        if (isNotOp) {

            hasDynamicExpr = false;

            paramExpr = (String) holder.value;

        } else if (hasDynamicExpr) { //如果是需要参数表达式

            //判读该操作是否需要参数表达式，默认大部分操作都需要右操作数，右操作数都是支持表达式的

            //优先使用表达式
            if (hasText(c.paramExpr())) {

                //优先使用注解定义的表达式

                paramExpr = c.paramExpr();

                hasDynamicExpr = false;

            } else if (isSubQuery) {

                hasDynamicExpr = holder.value != null;

                if (hasDynamicExpr) {
                    paramExpr = subQueryBuilder.apply(holder);
                }

            } else if (isExistsOp
                    && !isNotEmptyAnnotation(domain, aroundColumnPrefixFunc, ctxEvalFunc, c, op)
                    && holder.value instanceof CharSequence) {

                //如果是 Exist 操作，并且没有配置

                paramExpr = holder.value.toString();

                hasDynamicExpr = false;

            } else {

                int eleCount = 1;

                if (op.isExpandParamValue()) {
                    //操作是否可以展开参数，如 in , not in ,between 等

                    //参数之间的分隔符，仅对参数是字符串时有效
                    if (holder.value instanceof CharSequence) {
                        if (hasText(c.paramDelimiter())) {
                            holder.value = holder.value.toString().split(c.paramDelimiter());
                        } else if (expectType != null && !CharSequence.class.isAssignableFrom(expectType)) {
                            //关键逻辑，如果时可以展开参数的操作，并且期望的类型不是字符串，则用逗号分割数据
                            holder.value = holder.value.toString().split("[-,|\\s\\r\\n\\t]");
                        } else {
                            //
                        }
                    }

                    //如果数据库的目标字段类型检测到，并且不是字符串类型，并且参数值是字符串
                    //尝试自动解析成数组
                    if (expectType != null
//                        && !String.class.equals(expectType)  // 关键点
                            && (holder.value instanceof CharSequence
                            || holder.value instanceof String[])) {

                        holder.value = convertValue(expectType, holder.value, c, op);
                    }

                    if (c.filterNullValue()) {
                        //@todo 优化性能
                        holder.value = QueryAnnotationUtil.filterNullValue(holder.value, true);
                    }

                    eleCount = QueryAnnotationUtil.eleCount(holder.value);

                } else {
                    holder.value = convertValue(expectType, holder.value, c, op);
                }

                // 替换成 参数占位符
                paramExpr = genParamExpr(op.getParamDelimiter(), paramPlaceholder, eleCount);

                hasDynamicExpr = true;

            }

        } else if (isFieldExpand) {

            if (isSubQuery) {

                //如果查询对象为 null

                hasDynamicExpr = holder.value != null;

                if (hasDynamicExpr) {
                    fieldExpr = subQueryBuilder.apply(holder);
                }

            }

        }

        //自动加大挂号
        if ((hasText(c.paramExpr()) || isSubQuery) && !isExistsOp) {
            //尝试自动加挂号
            paramExpr = autoAroundParentheses("", paramExpr, "");
        }


        if (isFieldExpand && hasText(fieldExpr) && !isExistsOp) {
            //尝试自动加挂号
            //  fieldExpr = autoAroundParentheses("", fieldExpr, "");
        }

//        if (fieldExprConsumer != null) {
//            fieldExprConsumer.accept(fieldExpr);
//        }

        final String paramKey = "P_" + Math.abs(paramExpr.hashCode()) + "_" + System.currentTimeMillis();

        String tempOldParamExpr = paramExpr;

        if (hasDynamicExpr) {
            if (op.isNeedParamExpr()) {
                //动态参数，后面替换,需要替换参数
                tempOldParamExpr = paramExpr;
                paramExpr = "${:" + paramKey + "}";
            } else if (isFieldExpand) {
                tempOldParamExpr = fieldExpr;
                fieldExpr = "${:" + paramKey + "}";
            }
        }

        final String oldParamExpr = tempOldParamExpr;

        //如果需要参数的操作
        if (op.isNeedParamExpr()) {
            paramExpr = genCaseExpr(domain, aroundColumnPrefixFunc, ctxEvalFunc, paramExpr, c.paramCases());
            paramExpr = genFuncExpr(ctxEvalFunc, paramExpr, c.paramFuncs());
        }

        //如果需要展开参数，没有参数内容
        if (op.isExpandParamValue()
                && op.isNeedParamExpr()
                && !hasText(oldParamExpr)) {
            //如果需要展开参数，但又没有参数内容，被认为是无效的注解，直接忽略
            return "";
        }

        if (!op.isNeedParamExpr() && op.isNeedFieldExpr()) {
            // 如果是一个不需参数的操作，把参数中的 Map 类型参数，加入到上下文
            flattenParams(null, holder.value).stream()
                    .filter(v -> v instanceof Map)
                    .forEachOrdered((map) -> contexts.add((Map<String, ? extends Object>) map));
        }

        final List<Object> paramValues = new ArrayList<>(7);

        /// Function<String, String> genExpr = ql -> processParamPlaceholder(ql, paramPlaceholder, paramValues, contexts);

        // String desc() default "语句表达式生成规则： surroundPrefix + op.gen( func(fieldExpr), func([paramExpr or fieldValue])) +  surroundSuffix ";

        //===================================以下部分替换占位符参数等========================================
        //替换参数
        String ql;

        if (hasText(jsonArrayContainsFieldExpr)) {
            ql = c.surroundPrefix() + " "
                    + JsonExprSupport.jsonArrayContainsExpr(jsonArrayContainsFieldExpr, c.jsonPath(), paramExpr,
                    Op.NotContains.equals(op))
                    + " " + c.surroundSuffix();
        } else if (hasText(c.jsonPath()) && Op.Update.equals(op) && !c.incrementMode()) {
            ql = c.surroundPrefix() + " "
                    + rawFieldExpr + " = "
                    + JsonExprSupport.jsonSetExpr(rawFieldExpr, c.jsonPath(), paramExpr)
                    + " " + c.surroundSuffix();
        } else {
            ql = c.surroundPrefix() + " " + op.gen(fieldExpr, paramExpr) + " " + c.surroundSuffix();
        }

        //生成后的语句进行替换参数
        ql = processParamPlaceholder(ql, (key, ctxs) -> {

            //替换参数表达式和匹配参数
            if (key.equals(paramKey)) {

                paramValues.add(holder.value);

                //替换参数表达式
                return oldParamExpr;
            } else {

                paramValues.add(ObjectUtil.findValue(key, true, true, ctxs));

                return paramPlaceholder;
            }

        }, contexts).trim();

        //替换参数和 占位参数不能共存，如：  distinct ( g.name || :? || ${:v} || ${v})  中 :? 和 ${:v} 不能共存
        //
        if (paramValues.isEmpty()) {
            //关键逻辑如果没有替换参数出现，则原有的参数保存不变
            holder.value = Collections.emptyList();
        } else if (paramValues.size() == 1) {
            holder.value = paramValues.get(0);
        } else {
            holder.value = paramValues;
        }

        //文本变量替换
        //===================================以下部分替换文本========================================

        return surroundNotExpr(c, replace(ql, contexts, true,
                column -> aroundColumnPrefixFunc.apply(domain, column), null).trim());
    }

    private static boolean isJsonTextMatchOp(Op op) {
        return Op.Like.equals(op)
                || Op.NotLike.equals(op)
                || Op.Contains.equals(op)
                || Op.NotContains.equals(op)
                || Op.StartsWith.equals(op)
                || Op.NotStartsWith.equals(op)
                || Op.EndsWith.equals(op)
                || Op.NotEndsWith.equals(op);
    }


    private static void validateJsonPathUsage(Op op, JsonPathSpec jsonPathSpec, boolean incrementUpdate) {

        if (jsonPathSpec.isScalarOnlyAllowed()) {
            return;
        }

        if (Op.Update.equals(op)) {
            throw new StatementBuildException("JSON 路径 [" + jsonPathSpec.getRawPath() + "] 不支持在 Update 注解中使用多值路径");
        }

        if (Op.GroupBy.equals(op)
                || Op.Avg.equals(op)
                || Op.Sum.equals(op)
                || Op.Count.equals(op)
                || Op.Max.equals(op)
                || Op.Min.equals(op)) {
            throw new StatementBuildException("JSON 路径 [" + jsonPathSpec.getRawPath() + "] 不支持在统计注解中使用多值路径");
        }
    }

    private static String expandExpr(String delimiter, Object value, String defaultValue) {

        if (value == null) {
            return defaultValue;
        }

        if (value instanceof CharSequence) {
            return value.toString();
        }

        return QueryAnnotationUtil.tryExpandNestedObject(null, null, value).stream()
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .filter(StringUtils::hasText)
                .collect(Collectors.joining(delimiter));
    }

    /**
     * 如果有且只有一个元素，则只取第一个
     *
     * @param arrayOrSet
     * @return
     */
    public static Object tryGetFirstElementIfOnlyOne(Object arrayOrSet) {

        while (arrayOrSet != null) {

            if (arrayOrSet instanceof Collection) {
                Collection set = (Collection) arrayOrSet;

                if (set.size() == 1) {
                    arrayOrSet = set.toArray()[0];
                } else {
                    break;
                }

            } else if (arrayOrSet.getClass().isArray()) {

                if (Array.getLength(arrayOrSet) == 1) {
                    arrayOrSet = Array.get(arrayOrSet, 0);
                } else {
                    break;
                }

            } else {
                break;
            }
        }

        return arrayOrSet;
    }

    /**
     * @param eleType
     * @param value
     * @param c
     * @param op
     * @return
     */
    private static Object convertValue(Class<?> eleType, Object value, C c, Op op) {

        if (eleType == null || value == null) {
            return value;
        }

        final Class<?> valueClass = value.getClass();

        if (eleType.isAssignableFrom(valueClass)) {
            return value;
        }

        //只针对日期类型转换
        if (Date.class.isAssignableFrom(eleType)
                || Temporal.class.isAssignableFrom(eleType)) {

            if (valueClass.isArray()) {

                int idx = Array.getLength(value);

                Object newArray = eleType.isAssignableFrom(valueClass.getComponentType()) ? value : Array.newInstance(eleType, idx);

                while (idx-- > 0) {
                    Array.set(newArray, idx, tryConvertToDate(eleType, Array.get(value, idx), c.patterns()));
                }

                return newArray;

            } else if (value instanceof Collection) {
                Class<?> eleType2 = eleType;
                return ((Collection) value).stream().map(ele ->
                                tryConvertToDate(eleType2, ele, c.patterns()))
                        .collect(Collectors.toList());
            }
        }

        //尝试类型转换
        if (valueClass.isArray()
                || value instanceof Collection) {
            eleType = Array.newInstance(eleType, 0).getClass();
        }

        try {
            return ObjectUtil.convert(value, eleType);
        } catch (Exception e) {
            return value;
        }

    }

    /**
     * 尝试转成 Date 类型
     *
     * @param data
     * @param patterns
     * @return
     */
    @SneakyThrows
    private static Object tryConvertToDate(final Class<?> eleType, final Object data, String... patterns) {

        if (data == null) {
            return null;
        }

        String dataStr = data.toString();

        if (!StringUtils.hasText(dataStr)) {
            return null;
        }

        boolean hasPattern = patterns != null && patterns.length > 0;

        if (Date.class.isAssignableFrom(eleType)) {
            return hasPattern ? DateUtil.parse(dataStr, patterns).toJdkDate() : DateUtil.parse(dataStr).toJdkDate();
        } else if (Temporal.class.isAssignableFrom(eleType)) {

            return hasPattern ?
                    Stream.of(patterns).filter(StringUtils::hasText).map(format -> parseTemporal(eleType, dataStr, format)).findFirst().get()
                    : DateUtil.parseLocalDateTime(dataStr);

        }

        return data;
    }

    private static Temporal parseTemporal(Class<?> eleType, String dataStr, String pattern) {

        DateTimeParseException firstException = null;

        for (String format : new String[]{pattern, normalizeDatePattern(pattern)}) {

            if (!StringUtils.hasText(format)) {
                continue;
            }

            try {
                DateTimeFormatter formatter = DateTimeFormatter.ofPattern(format);

                if (LocalDate.class.isAssignableFrom(eleType)) {
                    return LocalDate.parse(dataStr, formatter);
                } else if (LocalTime.class.isAssignableFrom(eleType)) {
                    return LocalTime.parse(dataStr, formatter);
                } else if (LocalDateTime.class.isAssignableFrom(eleType)) {
                    TemporalAccessor parsed = formatter.parseBest(dataStr, LocalDateTime::from, LocalDate::from);
                    return parsed instanceof LocalDate ? ((LocalDate) parsed).atStartOfDay() : LocalDateTime.from(parsed);
                }

                return DateUtil.parseLocalDateTime(dataStr, format);
            } catch (DateTimeParseException e) {
                if (firstException == null) {
                    firstException = e;
                }
            }
        }

        throw firstException;
    }

    private static String normalizeDatePattern(String pattern) {
        return pattern != null && pattern.contains("M") ? pattern.replace('D', 'd') : pattern;
    }

    /**
     * 去除成对的小括号
     *
     * @param expr
     * @return
     */
    public static String trimParenthesesPair(String expr) {

        while (hasText(expr)
                && (expr = trimWhitespace(expr)).charAt(0) == '(') {
            if (expr.charAt(expr.length() - 1) == ')') {
                // (abc)
                expr = expr.substring(1, expr.length() - 1);
            } else {
                //退出循环
                break;
            }
        }

        return expr;
    }

    public static String surroundNotExpr(C c, String expr) {

        return c.not() && hasText(expr) ? autoAroundParentheses(" NOT(", expr, ") ") : expr;

    }


    /**
     * 测试一个注解是非空注解
     *
     * @param aroundColumnPrefixFunc
     * @param ctxEvalFunc
     * @param c
     * @param op
     * @return
     */
    public static boolean isNotEmptyAnnotation(String domain, @NotNull BiFunction<String, String, String> aroundColumnPrefixFunc, Function<String, Object> ctxEvalFunc, C c, Op op) {

        if (op == null) {
            op = c.op();
        }

        String fieldExpr = op.isNeedFieldExpr() ? genCaseExpr(domain, aroundColumnPrefixFunc, ctxEvalFunc, "", c.fieldCases()) : "";

        String paramExpr = op.isNeedParamExpr() ? genCaseExpr(domain, aroundColumnPrefixFunc, ctxEvalFunc, "", c.paramCases()) : "";

        fieldExpr = op.isNeedFieldExpr() ? genFuncExpr(ctxEvalFunc, fieldExpr, c.fieldFuncs()) : fieldExpr;

        paramExpr = op.isNeedParamExpr() ? genFuncExpr(ctxEvalFunc, paramExpr, c.paramFuncs()) : paramExpr;

        String ql = c.surroundPrefix() + c.value() + c.paramExpr() + fieldExpr + paramExpr + c.surroundSuffix();

        return hasText(ql);

    }

    /**
     * 构建子查询语句及参数
     *
     * @param holder
     * @return
     */
    public static String buildSubQuery(ValueHolder holder, MiniDao dao, final boolean isNative, Map<String, Object> context) {

        //如果查询对象为空，则直接返回表达式
        if (holder.value == null) {
            return holder.name;
        }

        SelectDaoImpl selectDao = new SelectDaoImpl(dao, isNative);

        //不允许改变NativeQL
        selectDao.setCanChangeNativeQL(false);

        if (context != null) {
            selectDao.setContext(context);
        }

        // selectDao.localParamPlaceholder = this.localParamPlaceholder;

        Object queryObj = holder.value;

        selectDao.appendByQueryObj(queryObj);

        String subStatement = selectDao.genFinalStatement();

        if (hasText(subStatement)) {
            holder.value = selectDao.genFinalParamList();
        } else {
            holder.value = Collections.emptyList();
        }

        return subStatement;
    }


    /**
     * 生成匹配条件
     * <p>
     * CASE sex
     * WHEN '1' THEN '男'
     * ELSE '其他'
     * END
     *
     * @param domain
     * @param aroundColumnPrefixFunc 字段处理函数
     * @param conditionEvalFunc      条件处理
     * @param expr
     * @param cases
     * @return
     */
    public static String genCaseExpr(String domain, @Nullable BiFunction<String, String, String> aroundColumnPrefixFunc,
                                     @NotNull Function<String, Object> conditionEvalFunc, final String expr, Case... cases) {

        return Stream.of(cases)
                //过滤条件匹配的 case
                .filter(aCase -> Optional.ofNullable(conditionEvalFunc).map(func -> (boolean) func.apply(aCase.condition())).orElse(true))
                //只找第一个
                .findFirst()
                .map(aCase ->
                        String.join(" ", "CASE",
                                //如果原值替换变量
                                C.ORIGIN_EXPR.equals(aCase.column()) ? expr :
                                        (aroundColumnPrefixFunc == null ? aCase.column() : aroundColumnPrefixFunc.apply(domain, aCase.column())),
                                Stream.of(aCase.whenOptions())
                                        .map(when -> String.join(" ", "WHEN", when.whenExpr(), "THEN", when.thenExpr()))
                                        .collect(Collectors.joining(" "))
                                , "ELSE", aCase.elseExpr(), "END")
                ).orElse(expr);
    }


    /**
     * 获取函数表达
     *
     * @param conditionEvalFunc
     * @param initExpr          初始化表达式
     * @param funcs
     * @return
     */
    public static String genFuncExpr(Function<String, Object> conditionEvalFunc, String initExpr, Func... funcs) {
        //允许没有名称
        return Stream.of(funcs)
                //  .filter(func -> StringUtils.hasText(func.value()))
                .filter(aCase -> Optional.ofNullable(conditionEvalFunc).map(func -> (boolean) func.apply(aCase.condition())).orElse(true))
                .reduce(initExpr,
                        (expr, func) ->
                                //{
                                String.join(" ",
                                        //1、函数名
                                        func.value(),
                                        //2、前包围
                                        func.prefix(),

                                        //3、组装参数
                                        Stream.of(func.params())
                                                //过滤空
                                                .filter(StringUtils::hasText)
                                                //如果参数是一个替换变量，直接替换成原表达式
                                                .map(param -> C.ORIGIN_EXPR.equals(param) ? expr : param)
                                                //过滤空
                                                .filter(StringUtils::hasText)
                                                //合并参数，并用逗号分隔
                                                .collect(Collectors.joining(func.paramDelimiter()))

                                        //4、后包围
                                        , func.suffix())
                        ,
                        (r1, r2) -> r2 //不是并行流的时候，这个表达式无意义
                );
    }

    /**
     * 尝试自动加上小括号，并自动处理重复小括号的问题
     *
     * @param expr
     * @return
     */
    public static String autoAroundParentheses(String prefix, String expr, String suffix) {

        expr = StringUtils.trimWhitespace(expr);

        if (expr.length() > 0) {

            prefix = StringUtils.trimWhitespace(prefix);
            suffix = StringUtils.trimWhitespace(suffix);

            //如果
            if (!prefix.endsWith("(")
                    && !suffix.startsWith(")")
                    && !expr.startsWith("(")
                    && !expr.endsWith(")")) {

                expr = "( " + expr + " )";

            }

            expr = prefix + " " + expr + " " + suffix;
        }

        return expr;
    }

    /**
     * 根据参数个数生成问号
     *
     * @param n
     * @return
     */
    static String genParamExpr(String delimiter, String txt, int n) {

        if (n < 1) {
            return "";
        }

        if (n == 1) {
            return txt;
        }

        StringBuilder buf = new StringBuilder();

        for (int i = 0; i < n; i++) {

            if (i > 0) {
                buf.append(delimiter).append(" ");
            }

            buf.append(txt);
        }

        return buf.toString();
    }

    /**
     * 参数替换辅助类
     * <p>
     * 占位符变量替换
     *
     * @param qlSection
     * @param contexts
     * @return
     */
    public static String processParamPlaceholder(String qlSection, BiFunction<String, List<Map<String, ? extends Object>>, String> biFunction,
                                                 List<Map<String, ? extends Object>> contexts) {

        if (!hasText(qlSection)) {
            return qlSection;
        }

        qlSection = replace(qlSection, contexts);

        return replace(jpaNamedParamStylePattern, qlSection, key -> biFunction.apply(key, contexts));

    }

    /**
     * 文本变量替换
     *
     * @param txt
     * @param contexts
     * @return
     */
    public static String replace(String txt, List<Map<String, ? extends Object>> contexts) {
        return replace(txt, contexts, true, null, null);
    }


    /**
     * 替换文本内容
     *
     * @param txt
     * @param isThrowExWhenKeyNotFound
     * @param contexts
     * @param fieldNameConverter
     * @return
     */
    public static String replace(String txt, List<Map<String, ? extends Object>> contexts, boolean isThrowExWhenKeyNotFound,
                                 Function<String, String> fieldNameConverter, Function<String, String> tableNameConverter) {

        if (!hasText(txt)) {
            return txt;
        }

        //替换普通变量
        // final String oldTxt = txt;

        txt = replace(groovyVarStylePattern, txt, key -> {

            Object v = ObjectUtil.findValue(key, true, isThrowExWhenKeyNotFound, contexts);

//            if (v == null) {
//                throw new StatementBuildException(String.format("expr {%s} var {%s} not found or null value in context", oldTxt, key));
//            }

//            允许返回null 字符串
            return "" + v;
        });

        //替换字段名称
        txt = replace(fieldVarStylePattern2, txt, fieldNameConverter);

        txt = replace(fieldVarStylePattern, txt, fieldNameConverter);

        //替换表名
        return replace(entityVarStylePattern, txt, tableNameConverter);

    }

    /**
     * spring el 求值
     *
     * @param rootObject
     * @param expression
     * @param contexts
     * @param <T>
     * @return
     */
    public static <T> T evalSpEL(final Object rootObject, String expression, List<Map<String, ?>> contexts) {

        if (contexts == null) {
            contexts = ExpressionUtils.isRestrictedExpressionScope() ? Collections.emptyList()
                    : Arrays.asList(DaoContext.getGlobalContext(), DaoContext.getThreadContext());
        }

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> variables = (List<Map<String, Object>>) (List<?>) contexts;
        return ExpressionUtils.evalSpEL(rootObject, null, SPEL_EXPRESSIONS.get(expression), variables, ctx -> {
            if (!ExpressionUtils.isRestrictedExpressionScope() && SpringContextHolder.getBeanFactory() != null) {
                ctx.setBeanResolver(new BeanFactoryResolver(SpringContextHolder.getBeanFactory()));
            }
        });

    }

    /**
     * 把占位符，替换掉
     *
     * @param pattern
     * @param txt
     * @param replaceFun 替换回调
     * @return
     */
    private static String replace(Pattern pattern, String txt, Function<String, String> replaceFun) {

        if (txt == null || txt.length() == 0 || replaceFun == null) {
            return txt;
        }

        Matcher matcher = pattern.matcher(txt);

        StringBuffer sb = new StringBuffer();

        boolean found = false;

        while (matcher.find()) {

            found = true;

            String key = matcher.group(2);

            //针对这种情况   " tr.F$:advertiserId"

            String prefix = "";

            //特别处理
            if (pattern == fieldVarStylePattern2) {
                key = key.replace("F$:", "");
                prefix = matcher.group(1);
            }

            //把占位符，替换掉
            matcher.appendReplacement(sb, prefix + replaceFun.apply(key));
        }

        if (found) {
            matcher.appendTail(sb);
        }


        return found ? sb.toString() : txt;
    }

    static String nullSafe(String txt) {
        return txt != null ? txt : "";
    }

    /**
     * 获取要抓取的属性的jpa 抓取表达式
     * <p>
     * 如， parent.parent.parent.name  将返回 parent.parent.parent
     *
     * @param type
     * @param alias
     * @param propertyExpr
     * @return
     */
    public static String getExprForJpaJoinFetch(Class type, String alias, String propertyExpr) {

        if (type == null) {
            return propertyExpr;
        }

        StringBuilder sb = new StringBuilder();

        //如果有别名
        if (hasText(alias)) {

            String prefix = alias.trim() + ".";

            if (propertyExpr.startsWith(prefix)) {
                propertyExpr = propertyExpr.substring(prefix.length());
            }

            sb.append(alias.trim());

        }


        ResolvableType parentTypeHolder = ResolvableType.forClass(type);

        String[] names = propertyExpr.split("\\.");

        String joinAlias = "";

        for (String name : names) {

            if (!hasText(name)) {
                continue;
            }

            //尝试处理别名
            int aliasIdx = name.indexOf(' ');

            if (aliasIdx != -1) {

                //只取第一个别名
                if (!hasText(joinAlias)) {
                    joinAlias = name.substring(aliasIdx);
                }

                name = name.substring(0, aliasIdx);

            }

            Field field = ReflectionUtils.findField(type, name);

            if (field == null) {
                break;
            }

            parentTypeHolder = ResolvableType.forField(field, parentTypeHolder);

            type = parentTypeHolder.resolve();

            //如果解析不到类型
            if (type == null) {
                break;
            }


            //如果是简单属性
            if (BeanUtils.isSimpleValueType(type)) {
                break;
            }

            if (sb.length() > 0) {
                sb.append(".");
            }

            sb.append(name);

            //如果集合
            if (Collection.class.isAssignableFrom(type)) {
                break;
            }

        }

        if (hasText(joinAlias)
                && sb.length() > 0) {
            sb.append(" ").append(joinAlias);
        }

        String result = sb.toString().trim();

        return hasText(alias) && alias.trim().equals(result) ? "" : result;
    }


//    public static String getTableName(Class<?> entityClass) {
//
//        Table table = entityClass.getAnnotation(Table.class);
//
//        if (table != null && StringUtils.hasText(table.name())) {
//
//            return table.name();
//        }
//
//        Entity entity = entityClass.getAnnotation(Entity.class);
//
//        if (entity != null && StringUtils.hasText(entity.name())) {
//            return entity.name();
//        }
//
//        return null;
//    }


    /// ////////////////////////////////////////////////////////////生成连接语句//////////////////////////////////////////

    public static boolean isValidClass(Class type) {
        return type != null
                && !(type == Void.class || type == void.class);
    }

    public static boolean isEntityClass(Class type) {
        return isValidClass(type) && (type.isAnnotationPresent(Entity.class) || type.isAnnotationPresent(MappedSuperclass.class));
    }

    /**
     * 是否非空 null 或是空字符串
     *
     * @param value
     * @return
     */
    public static boolean isNotEmpty(Object value) {
        return ExpressionUtils.isNotEmpty(value);
    }

    public static boolean isEmpty(Object value) {
        return ExpressionUtils.isEmpty(value);
    }

    /**
     * 获取默认别名
     *
     * @param entityClass
     * @return
     */
    public static String getDefaultAlias(Class<?> entityClass) {

        Assert.isTrue(isEntityClass(entityClass), entityClass.getName() + "不是一个JPA实体类");

        String eClass = entityClass.getPackage().getName() + ".E_" + entityClass.getSimpleName();

        try {
            return (String) ClassUtils.forName(eClass, null).getField("ALIAS").get(null);
        } catch (Exception e) {
            return EntityClassSupplier.getAlias(entityClass);
            // throw new StatementBuildException(entityClass.getName() + "获取默认别名失败，错误：" + e.getMessage());
        }

    }

    /**
     * 自动生成连接语句
     *
     * @param miniDao
     * @param isNative         是否是原生查询
     *                         //     * @param nativeTableNameConverter  表名转化器
     *                         //     * @param nativeColumnNameConverter 列名转化器
     * @param entityClass      主表
     * @param tableOrStatement 主表
     * @param alias            主表别名
     * @param joinOptions      连接选项
     * @return
     */
    public static String genJoinStatement(MiniDao miniDao, boolean isNative,
                                          BiConsumer<String, Class> aliasCacheFunc,
//                                          Function<String, String> nativeTableNameConverter,
//                                          Function<String, String> nativeColumnNameConverter,
                                          Class entityClass, String tableOrStatement,
                                          String alias, JoinOption... joinOptions) {

        StringBuilder builder = new StringBuilder();

        if (joinOptions == null
                || joinOptions.length < 1) {
            return "";
        }

        if (!hasText(tableOrStatement) && entityClass == null) {
            throw new StatementBuildException("多表关联时，entityClass 或 tableOrStatement 必须指定一个");
        }

        if (entityClass == null) {
            entityClass = miniDao.getEntityClass(tableOrStatement);
        }

        //获取自动别名
        if (!hasText(alias) && isEntityClass(entityClass)) {
            alias = getDefaultAlias(entityClass);
        }

        if (!hasText(alias)) {
            throw new StatementBuildException("多表关联时，别名不允许为空");
        }

        Map<String, Class> aliasMap = new HashMap<>(joinOptions.length + 1);

        //别名转换成小写
        aliasMap.put(alias.trim().toLowerCase(), entityClass);
        if (aliasCacheFunc != null) {
            aliasCacheFunc.accept(alias, entityClass);
        }

        //添加默认别名
        for (JoinOption joinOption : joinOptions) {

            Class<?> joinClass = isEntityClass(joinOption.entityClass()) ? joinOption.entityClass() : getEntityClassByTableName(joinOption.tableOrStatement());

            String joinAlias = joinOption.alias();

            if (!hasText(joinAlias) && isEntityClass(joinClass)) {
                joinAlias = getDefaultAlias(joinClass);
            }

            if (!hasText(joinAlias)) {
                throw new StatementBuildException("多表关联时，别名alias不允许为空, " + joinOption);
            }
            //转换为小写
            joinAlias = joinAlias.trim().toLowerCase();

            Assert.isFalse(aliasMap.containsKey(joinAlias), "别名[{}]重复", joinAlias);

            aliasMap.put(joinAlias, joinClass);

            if (aliasCacheFunc != null) {
                aliasCacheFunc.accept(joinAlias, joinClass);
            }
        }


        //准备生成连接语句

        for (JoinOption joinOption : joinOptions) {

            if (joinOption.type() == null
                    || joinOption.type() == Fetch.JoinType.None) {
                throw new StatementBuildException(joinOption + " type 连接类型必须指定");
            }

            Class<?> selfEntityClass = isEntityClass(joinOption.entityClass()) ? joinOption.entityClass() : getEntityClassByTableName(joinOption.tableOrStatement());

            String selfAlias = joinOption.alias();

            if (!hasText(selfAlias) && isEntityClass(selfEntityClass)) {
                selfAlias = getDefaultAlias(selfEntityClass);
            }

            if (!hasText(selfAlias)) {
                throw new StatementBuildException("多表关联时，别名alias不允许为空, " + joinOption);
            }

            //转换为小写
            selfAlias = selfAlias.trim().toLowerCase();


            // selfEntityClass 优先于 tableOrStatement 属性
            String fromStatement = genFromStatement(miniDao, isNative, selfEntityClass, joinOption.tableOrStatement(), selfAlias);

            if (!hasText(fromStatement)) {
                throw new StatementBuildException(joinOption + ": 多表关联时，entityClass 或 tableOrStatement 必须指定一个");
            }

            builder.append(" ")
                    .append(joinOption.type().name()).append(" Join ")
                    .append(fromStatement).append(" On ");

            //优先使用连接表达式
            if (StringUtils.hasText(joinOption.onExpr())) {
                builder.append(joinOption.onExpr()).append(" ");
                continue;
            }


            ////////////////////自动生成 ON 表达式 ////////////////////////

            String joinTargetAlias = joinOption.joinTargetAlias();

            Class<?> joinTargetClass = null;

            if (!hasText(joinTargetAlias)) {
                //没有指定，默认关联到主表别名
                joinTargetAlias = alias;
                //没有指定，默认关联到主表实体类
                joinTargetClass = entityClass;

            } else {

                joinTargetClass = aliasMap.get(joinTargetAlias.trim().toLowerCase());

                //别名找不到对应的实体类
                Assert.notNull(joinTargetClass, joinTargetAlias + ": 无法确定关联的目标实体");
            }

            if (!hasText(joinTargetAlias)) {
                throw new StatementBuildException(joinOption + ": 无法确定关联的目标");
            }

            joinTargetAlias = joinTargetAlias.trim().toLowerCase();


            String targetJoinColumn = joinOption.joinTargetColumn();

            if (!hasText(targetJoinColumn) && selfEntityClass != null) {
                //尝试自动获取字段名
                List<String> refFieldNames = getRefFieldNames(aliasMap.get(joinTargetAlias), selfEntityClass);

                if (refFieldNames != null && refFieldNames.size() == 1) {
                    targetJoinColumn = refFieldNames.get(0);
                }

                //如果无法获得，尝试自动获取目标表的主键
                if (!hasText(targetJoinColumn)
                        && refFieldNames.size() == 0) {

                    targetJoinColumn = miniDao.getPKName(aliasMap.get(joinTargetAlias));
                }
            }

            if (!hasText(targetJoinColumn)) {
                throw new StatementBuildException(joinOption + ": 无法确定关联的目标列，没有或是存在多个关联字段");
            }

            String selfJoinColumn = joinOption.joinColumn();

            if (!hasText(selfJoinColumn) && miniDao != null && selfEntityClass != null) {
                //@todo 实现获取表的主键名称
                selfJoinColumn = miniDao.getPKName(selfEntityClass);
            }

            if (!hasText(selfJoinColumn)) {
                throw new StatementBuildException(joinOption + ": 无法确定关联的列");
            }

            if (selfJoinColumn.startsWith(C.FIELD_PREFIX)) {
                selfJoinColumn = selfJoinColumn.substring(C.FIELD_PREFIX.length());
            }

            if (targetJoinColumn.startsWith(C.FIELD_PREFIX)) {
                targetJoinColumn = targetJoinColumn.substring(C.FIELD_PREFIX.length());
            }

            String selfPkName = miniDao != null && selfEntityClass != null ? miniDao.getPKName(selfEntityClass) : null;

            if (!isNative
                    && hasText(selfPkName)
                    && selfPkName.equals(selfJoinColumn)
                    && !targetJoinColumn.contains(".")
                    && Optional.ofNullable(getRefFieldNames(joinTargetClass, selfEntityClass))
                    .orElse(Collections.emptyList())
                    .contains(targetJoinColumn)) {
                targetJoinColumn = targetJoinColumn + "." + selfPkName;
            }

            //如果是 SQL 原生查询，需要转换列名
            if (isNative) {

                targetJoinColumn = miniDao.getColumnName(joinTargetClass, targetJoinColumn);

                selfJoinColumn = miniDao.getColumnName(selfEntityClass, selfJoinColumn);
            }

            if (!targetJoinColumn.contains(".")) {
                //如果不包含表达式
                builder.append(joinTargetAlias).append(".");
            }

            builder.append(targetJoinColumn).append(" = ");

            if (!selfJoinColumn.contains(".")) {
                //如果不包含表达式
                builder.append(selfAlias).append(".");
            }

            builder.append(selfJoinColumn).append(" ");

        }

        return builder.toString();
    }


    /**
     * entityClass 优先于 tableOrStatement 属性
     *
     * @param miniDao
     * @param isNative
     * @param entityClass      优先于 tableOrStatement 属性
     * @param tableOrStatement
     * @param alias
     * @return
     */
    public static String genFromStatement(MiniDao miniDao, boolean isNative, Class entityClass, String tableOrStatement, String alias) {

        if (isEntityClass(entityClass)) {

            tableOrStatement = entityClass.getName();

            if (isNative && miniDao != null) {
                //尝试获取表名
                tableOrStatement = miniDao.getTableName(entityClass);
            }

        } else if (hasText(tableOrStatement)) {

            //如果时表达式，不是表名，则加上挂号
            if (tableOrStatement.trim().contains(" ")) {
                tableOrStatement = "(" + tableOrStatement + ")";
            }

        } else {
            return "";
        }

        if (isNative && miniDao != null) {
            tableOrStatement = miniDao.getNamingStrategy().toPhysicalTableName(tableOrStatement, null);
        }

        return tableOrStatement + " " + nullSafe(alias);
    }


    /**
     * 在 owner 中 查找字段为fieldClass的字段名称
     *
     * @param owner
     * @param fieldClass
     * @return
     */
    public static List<String> getRefFieldNames(Class<?> owner, Class<?> fieldClass) {

        if (owner == null || fieldClass == null) {
            return null;
        }

        String key = owner.getName() + "_" + fieldClass.getName();

        List<String> value = refCache.get(key);


        if (value == null) {

            value = new ArrayList<>(2);

            final List<String> ref = value;

            //Field field = ReflectionUtils.findField(owner, null, fieldClass);

            ResolvableType ownerType = ResolvableType.forClass(owner);

            ReflectionUtils.doWithFields(owner, new ReflectionUtils.FieldCallback() {
                @Override
                public void doWith(Field field) throws IllegalArgumentException, IllegalAccessException {

                    Class<?> resolve = ResolvableType.forField(field, ownerType).resolve(field.getType());

                    if (fieldClass == resolve) {
                        ref.add(field.getName());
                    }

                }
            });

            refCache.put(key, value);
        }

        return value;
    }

    ///////////////////////////////////////////////////////////////生成连接语句//////////////////////////////////////////
}
