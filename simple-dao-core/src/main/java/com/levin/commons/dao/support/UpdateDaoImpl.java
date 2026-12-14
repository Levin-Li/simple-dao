package com.levin.commons.dao.support;


import cn.hutool.core.lang.Assert;
import cn.hutool.core.util.StrUtil;
import com.levin.commons.dao.*;
import com.levin.commons.dao.annotation.update.Update;
import com.levin.commons.dao.exception.StatementBuildException;
import com.levin.commons.dao.util.ExprUtils;
import com.levin.commons.dao.util.QueryAnnotationUtil;
import org.springframework.beans.BeanUtils;
import org.springframework.core.ResolvableType;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.transaction.annotation.Transactional;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import static org.springframework.util.StringUtils.hasText;

/**
 * 更新Dao实现类
 * 本类是一个非线程安全类，不要重复使用，应该重新创建使用。
 *
 * @param <T>
 */
public class UpdateDaoImpl<T>
        extends ConditionBuilderImpl<UpdateDao<T>, T>
        implements UpdateDao<T> {

    final SimpleList<String> updateColumns = new SimpleList<>(true, new ArrayList(5), " , ");

    final List<List<Object>> updateParamValues = new ArrayList<>(7);
    private final Map<String, Integer> jsonAssignments = new HashMap<>();

    static final String UPDATE_PACKAGE_NAME = Update.class.getPackage().getName();

    boolean throwExWhenNoColumnForUpdate = true;

    {
        //默认为安全模式
        safeMode = true;
    }

    public UpdateDaoImpl() {
        this(null, true);
    }

    public UpdateDaoImpl(MiniDao dao, boolean isNative) {
        super(dao, isNative);
    }

    public UpdateDaoImpl(MiniDao dao, boolean isNative, Class<T> entityClass, String alias) {
        super(dao, isNative, entityClass, alias);
    }

    public UpdateDaoImpl(MiniDao dao, boolean isNative, String tableName, String alias) {
        super(dao, isNative, tableName, alias);
    }

    @Override
    public UpdateDao<T> setByStatement(Boolean isAppend, String statement, Object... paramValues) {

        if (Boolean.TRUE.equals(isAppend)
                && hasText(statement)) {
            append(statement, paramValues);
        }

        return this;
    }

    @Override
    public UpdateDao<T> setNull(Boolean isAppend, String... entityAttrNames) {

        if (Boolean.TRUE.equals(isAppend) && entityAttrNames != null) {
            for (String entityAttrName : entityAttrNames) {
                if (hasText(entityAttrName)) {
                    append(aroundColumnPrefix(entityAttrName) + " = NULL");
                }
            }
        }

        return this;
    }

    /**
     * 设置更新字段
     *
     * @param isAppend                             是否加入表达式，方便链式调
     * @param incrementMode                        是否增量模式
     * @param autoConvertNullValueForIncrementMode 增量模式时，是否自动转换空值
     * @param entityAttrName                       需要更新的属性名，会自动尝试加上别名
     * @param paramValue                           参数值
     * @return
     */
    @Override
    public UpdateDao<T> set(Boolean isAppend, boolean incrementMode, boolean autoConvertNullValueForIncrementMode, String entityAttrName, Object paramValue) {

        if (!Boolean.TRUE.equals(isAppend)
                || StrUtil.isBlank(entityAttrName)) {
            return this;
        }

        //参数值为空, 则直接调用设置为NULL
        if (paramValue == null) {
            return setNull(true, entityAttrName);
        }

        String expr = aroundColumnPrefix(entityAttrName) + " = " + getParamPlaceholder();

        //是否增量模式
        if (incrementMode) {

            ValueHolder<Object> holder = new ValueHolder<>(paramValue);

            expr = genIncrementExpr(isNative(), autoConvertNullValueForIncrementMode, entityAttrName, null, null, expr, holder);

            //参数
            paramValue = holder.value;
        }

        if (paramValue != null
                && !(paramValue instanceof ValueHolder)
                && !(paramValue instanceof Map)
                && !(paramValue instanceof PrimitiveValueWrapper)
                && !(incrementMode && isFlattenedPrimitiveValueWrapperList(paramValue))
                && !BeanUtils.isSimpleValueType(paramValue.getClass())) {

            //转为包装类
            paramValue = PrimitiveValueWrapper.of(paramValue);
        }

        append(expr, paramValue);

        return this;
    }

    @Override
    public UpdateDao<T> jsonSet(String entityAttrName, String jsonPath, Object paramValue) {

        if (StrUtil.isBlank(entityAttrName)) {
            return this;
        }

        JsonPathSpec jsonPathSpec = requireMutationJsonPath(jsonPath, "jsonSet");

        String fieldExpr = aroundColumnPrefix(entityAttrName);
        appendJson(fieldExpr, document -> JsonExprSupport.jsonSetExpr(document, jsonPathSpec.getRawPath(), getParamPlaceholder()),
                wrapJsonParam(paramValue));

        return this;
    }

    @Override
    public UpdateDao<T> jsonReplace(String entityAttrName, String jsonPath, Object paramValue) {

        if (StrUtil.isBlank(entityAttrName)) {
            return this;
        }

        JsonPathSpec jsonPathSpec = requireMutationJsonPath(jsonPath, "jsonReplace");

        String fieldExpr = aroundColumnPrefix(entityAttrName);
        appendJson(fieldExpr, document -> JsonExprSupport.jsonReplaceExpr(document, jsonPathSpec.getRawPath(), getParamPlaceholder()),
                wrapJsonParam(paramValue));

        return this;
    }

    @Override
    public UpdateDao<T> jsonInsert(String entityAttrName, String jsonPath, Object paramValue) {

        if (StrUtil.isBlank(entityAttrName)) {
            return this;
        }

        JsonPathSpec jsonPathSpec = requireMutationJsonPath(jsonPath, "jsonInsert");

        String fieldExpr = aroundColumnPrefix(entityAttrName);
        appendJson(fieldExpr, document -> JsonExprSupport.jsonInsertExpr(document, jsonPathSpec.getRawPath(), getParamPlaceholder()),
                wrapJsonParam(paramValue));

        return this;
    }

    @Override
    public UpdateDao<T> jsonRemove(String entityAttrName, String... jsonPathList) {

        if (StrUtil.isBlank(entityAttrName) || jsonPathList == null || jsonPathList.length == 0) {
            return this;
        }

        String[] rawPathList = new String[jsonPathList.length];

        for (int i = 0; i < jsonPathList.length; i++) {
            rawPathList[i] = requireMutationJsonPath(jsonPathList[i], "jsonRemove").getRawPath();
        }

        String fieldExpr = aroundColumnPrefix(entityAttrName);
        appendJson(fieldExpr, document -> JsonExprSupport.jsonRemoveExpr(document, rawPathList));

        return this;
    }

    @Override
    public UpdateDao<T> jsonMergePatch(String entityAttrName, Object patchValue) {

        if (StrUtil.isBlank(entityAttrName)) {
            return this;
        }

        String fieldExpr = aroundColumnPrefix(entityAttrName);
        appendJson(fieldExpr, document -> JsonExprSupport.jsonMergepatchExpr(document, getParamPlaceholder()),
                wrapJsonParam(patchValue));

        return this;
    }

    @Override
    public UpdateDao<T> jsonArrayAppend(String entityAttrName, String jsonPath, Object paramValue) {

        if (StrUtil.isBlank(entityAttrName)) {
            return this;
        }

        JsonPathSpec jsonPathSpec = requireMutationJsonPath(hasText(jsonPath) ? jsonPath : "$", "jsonArrayAppend");

        String fieldExpr = aroundColumnPrefix(entityAttrName);
        List<PrimitiveValueWrapper<?>> pList = flattenJsonArrayValues(paramValue);

        if (pList.isEmpty()) {
            return this;
        }

        appendJson(fieldExpr, document -> JsonExprSupport.jsonArrayAppendExpr(
                        "COALESCE(" + document + " , " + JsonExprSupport.jsonArrayExpr() + ")",
                        jsonPathSpec.getRawPath(),
                        String.join(", ", pList.stream().map(item -> getParamPlaceholder()).toList())),
                pList.size() == 1 ? pList.get(0) : pList);

        return this;
    }

    @Override
    public UpdateDao<T> jsonArrayInsert(String entityAttrName, String jsonPath, Object paramValue) {

        if (StrUtil.isBlank(entityAttrName)) {
            return this;
        }

        JsonPathSpec jsonPathSpec = requireMutationJsonPath(jsonPath, "jsonArrayInsert");

        String fieldExpr = aroundColumnPrefix(entityAttrName);
        List<PrimitiveValueWrapper<?>> pList = flattenJsonArrayValues(paramValue);

        if (pList.isEmpty()) {
            return this;
        }

        appendJson(fieldExpr, document -> JsonExprSupport.jsonArrayInsertExpr(
                        "COALESCE(" + document + " , " + JsonExprSupport.jsonArrayExpr() + ")",
                        jsonPathSpec.getRawPath(),
                        String.join(", ", pList.stream().map(item -> getParamPlaceholder()).toList())),
                pList.size() == 1 ? pList.get(0) : pList);

        return this;
    }

    private JsonPathSpec requireMutationJsonPath(String jsonPath, String methodName) {

        JsonPathSpec jsonPathSpec = JsonPathSpec.parse(jsonPath);

        if (jsonPathSpec.isMultiValued()) {
            throw new StatementBuildException("JSON 路径 [" + jsonPathSpec.getRawPath() + "] 不支持在 " + methodName + " 中使用多值路径");
        }

        return jsonPathSpec;
    }

    private List<PrimitiveValueWrapper<?>> flattenJsonArrayValues(Object paramValue) {
        return QueryAnnotationUtil.flattenParams(null, paramValue).stream()
                .flatMap(item -> {
                    Object value = item instanceof PrimitiveValueWrapper ? ((PrimitiveValueWrapper<?>) item).get() : item;
                    if (value instanceof Iterable || (value != null && value.getClass().isArray())) {
                        return QueryAnnotationUtil.flattenParams(null, value).stream()
                                .map(this::toJsonParam);
                    }
                    return java.util.stream.Stream.of(toJsonParam(item));
                })
                .toList();
    }

    private PrimitiveValueWrapper<?> toJsonParam(Object item) {
        if (item instanceof JsonParam) {
            return (JsonParam<?>) item;
        }
        Object value = item instanceof PrimitiveValueWrapper ? ((PrimitiveValueWrapper<?>) item).get() : item;
        return JsonParam.of(value);
    }

    private boolean isFlattenedPrimitiveValueWrapperList(Object paramValue) {
        return paramValue instanceof Iterable
                && QueryAnnotationUtil.flattenParams(null, paramValue).stream()
                .allMatch(PrimitiveValueWrapper.class::isInstance);
    }

    private Object wrapJsonParam(Object paramValue) {
        // 实体 JSON 列会触发通用原子值包装。路径写入应按实际值类型绑定，
        // 普通字符串不能当作已序列化的 JSON 文档。
        if (paramValue instanceof PrimitiveValueWrapper<?> wrapper && !(paramValue instanceof JsonParam)) {
            paramValue = wrapper.get();
        }
        if (paramValue == null) {
            return JsonParam.of("null");
        }

        if (paramValue instanceof JsonParam) {
            return paramValue;
        }

        if (!(paramValue instanceof ValueHolder)
                && !BeanUtils.isSimpleValueType(paramValue.getClass())) {
            return JsonParam.of(paramValue);
        }

        return paramValue;
    }

    // 同列只占一个 SET 和参数槽。后续操作以上一步的结果为输入，参数也留在该列的位置。
    private void appendJson(String field, UnaryOperator<String> mutation, Object... values) {
        Integer index = jsonAssignments.get(field);
        String prefix = field + " = ";
        if (index == null) {
            String expression = mutation.apply(field);
            jsonAssignments.put(field, updateColumns.size());
            updateColumns.add(prefix + expression);
            List<Object> parameters = new ArrayList<>();
            Collections.addAll(parameters, values);
            updateParamValues.add(parameters);
            return;
        }
        List<String> columns = updateColumns.getList();
        String previous = columns.get(index).substring(prefix.length());
        columns.set(index, prefix + mutation.apply(previous));
        Collections.addAll(updateParamValues.get(index), values);
    }

    private void append(String expr, Object... values) {
        if (updateColumns.add(expr)) {
            updateParamValues.add(values == null ? Collections.singletonList(null) : java.util.Arrays.asList(values));
        }
    }

    @Override
    public UpdateDao<T> disableThrowExWhenNoColumnForUpdate() {

        throwExWhenNoColumnForUpdate = false;

        return this;
    }

    /** 受控更新不接受一段表达式偷偷携带多个赋值或注释吞掉后续WHERE。 */
    private boolean isSingleScopedAssignment(String expression) {
        int depth = 0;
        char quote = 0;
        for (int i = 0; i < expression.length(); i++) {
            char c = expression.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    if (i + 1 < expression.length() && expression.charAt(i + 1) == quote) i++;
                    else quote = 0;
                } else if (c == '\\' && i + 1 < expression.length()) i++;
                continue;
            }
            if (c == '\'' || c == '"' || c == '`') quote = c;
            else if (c == '(') depth++;
            else if (c == ')') { if (--depth < 0) return false; }
            else if (c == ';' || c == '#') return false;
            else if (c == ',' && depth == 0) return false;
            else if (i + 1 < expression.length()
                    && (c == '-' && expression.charAt(i + 1) == '-'
                    || c == '/' && expression.charAt(i + 1) == '*')) return false;
        }
        return quote == 0 && depth == 0;
    }

    @Override
    protected Map<String, Object> mandatoryAssignments(MandatoryCondition condition) {
        Map<String, Object> assignments = new java.util.HashMap<>();
        java.util.Set<String> protectedProperties = new java.util.HashSet<>();
        condition.getBranches().forEach(branch -> protectedProperties.addAll(branch.keySet()));
        Map<String, String> columns = new java.util.HashMap<>();
        for (Class<?> type = entityClass; type != null && type != Object.class; type = type.getSuperclass()) {
            for (java.lang.reflect.Field field : type.getDeclaredFields()) {
                if (!java.lang.reflect.Modifier.isStatic(field.getModifiers()))
                    columns.put(aroundColumnPrefix(field.getName()).replaceAll("\\s+", ""), field.getName());
            }
        }
        List<String> expressions = updateColumns.getList();
        for (int index = 0; index < expressions.size(); index++) {
            String expression = expressions.get(index);
            if (!isSingleScopedAssignment(expression))
                throw new com.levin.commons.dao.exception.DaoSecurityException("Cannot verify compound update expression for scoped entity");
            int equals = expression.indexOf('=');
            String lhs = equals < 0 ? "" : expression.substring(0, equals).replaceAll("\\s+", "");
            String property = columns.get(lhs);
            if (property == null)
                throw new com.levin.commons.dao.exception.DaoSecurityException("Cannot verify update expression for scoped entity");
            if (!protectedProperties.contains(property)) continue;
            String rhs = expression.substring(equals + 1).trim();
            List<?> parameters = QueryAnnotationUtil.flattenParams(null, updateParamValues.get(index));
            Object value;
            if (rhs.equalsIgnoreCase("NULL") && parameters.isEmpty()) value = null;
            else if (rhs.equals(getParamPlaceholder()) && parameters.size() == 1) {
                value = parameters.get(0);
                if (value instanceof PrimitiveValueWrapper) value = ((PrimitiveValueWrapper<?>) value).get();
                ResolvableType type = QueryAnnotationUtil.getFieldType(entityClass, property, null);
                value = com.levin.commons.dao.util.ObjectUtil.convert(value, type.resolve());
            } else throw new com.levin.commons.dao.exception.DaoSecurityException("Cannot verify scoped property assignment: " + property);
            if (assignments.containsKey(property))
                throw new com.levin.commons.dao.exception.DaoSecurityException("Repeated scoped property assignment: " + property);
            assignments.put(property, value);
        }
        return assignments;
    }

    @Override
    public String genFinalStatement() {

        StringBuilder ql = new StringBuilder();

        //没有需要更新的字段
        if (updateColumns.length() == 0 && throwExWhenNoColumnForUpdate) {
            throw new StatementBuildException("no columns to update");
        }

        String whereStatement = genWhereStatement(EntityOption.Action.Update);

        ql.append(" Update ")
                .append(genEntityStatement())
                .append(" Set ")
                .append(updateColumns)
                .append(whereStatement)
                .append(" ").append(lastStatements.isEmpty() ? getLimitStatement() : lastStatements);

        return replaceVar(ql.toString());
    }

    /**
     * 是否有要更新的列
     * <p>
     * 2018.3.30 增加
     *
     * @return
     */
    @Override
    public boolean hasColumnsForUpdate() {
        return (updateColumns.length() > 0);
    }


    @Override
    public List genFinalParamList() {
        return QueryAnnotationUtil.flattenParams(null, getDaoContextValues(), updateParamValues, getWhereParamValues(), getMandatoryParamValues(), getLastStatementParamValues());
    }

    @Transactional(rollbackFor = RuntimeException.class)
    @Override
    public int update() {

        checkAction(EntityOption.Action.Update, null);

        String statement = genFinalStatement();

        if (!hasColumnsForUpdate() && !throwExWhenNoColumnForUpdate) {
            logger.warn("忽略没有要更新列的更新语句[" + statement + "]");
            return -1;
        }

        try {
            dao.setCurrentThreadMaxLimit(isSafeMode() ? getSafeModeMaxLimit() : -1);
            return dao.update(isNative(), rowStart, rowCount, statement, genFinalParamList());
        } finally {
            dao.setCurrentThreadMaxLimit(null);
        }
    }

    protected int testUpdateRows(int maxResult) {

        checkAction(EntityOption.Action.Update, null);


        StringBuilder ql = new StringBuilder();

        //没有需要更新的字段
        if (updateColumns.length() == 0 && throwExWhenNoColumnForUpdate) {
            throw new StatementBuildException("no columns to update");
        }

        String whereStatement = genWhereStatement(EntityOption.Action.Update);

        ql.append(" Select 1 From ")
                .append(genEntityStatement())

                .append(whereStatement)
                .append(" ").append(lastStatements.isEmpty() ? getLimitStatement() : lastStatements);

        final String jpql = replaceVar(ql.toString());

        List<Object> resultList = dao.find(isNative(), null, 0, maxResult, jpql, QueryAnnotationUtil.flattenParams(null, getDaoContextValues(), getWhereParamValues(), getMandatoryParamValues(), getLastStatementParamValues()));

        return resultList.size();
    }


    /**
     * @return
     */
    @Override
    @Transactional(rollbackFor = RuntimeException.class)
    public boolean singleUpdate() {

        // 2026.9.6 修复
        //因为hibernate bug, 在多表继承的情况下， 更新设置  setRowCount 会报错
        // 导致 这个方法被注释 加这个设置条件，本意主要是为了避免这个大规模的发生表扫描，或者大规模的这种回滚段事误
        //  setRowCount(2);

        int n = testUpdateRows(2);

        if (n > 1) {
            throw new IncorrectResultSizeDataAccessException(n + "条记录会被预期更新，预期小于等于1条", 1, n);
        }

        int maxResult = getRowCount();

        setRowCount(-1);
        disableSafeMode();

        try {
            n = update();
        } finally {
            //恢复原值
            setRowCount(maxResult);
            this.safeMode = true;
        }


        if (n > 1) {
            throw new IncorrectResultSizeDataAccessException(n + "条记录被更新，预期小于等于1条", 1, n);
        }

        return n == 1;
    }

    /**
     * @return
     */
    @Override
    @Transactional(rollbackFor = RuntimeException.class)
    public void uniqueUpdate() {

        // 2026.9.6 修复
        //因为hibernate bug, 在多表继承的情况下， 更新设置  setRowCount 会报错
        // 导致 这个方法被注释， 加这个设置条件，本意主要是为了避免这个大规模的发生表扫描，或者大规模的这种回滚段事误
        // setRowCount(2);

        int n = testUpdateRows(2);

        if (n != 1) {
            throw new IncorrectResultSizeDataAccessException(n + "条记录被更新，预期有且仅有1条", 1, n);
        }


        int maxResult = getRowCount();

        setRowCount(-1);
        disableSafeMode();

        try {
            n = update();
        } finally {
            //恢复原值
            setRowCount(maxResult);
            this.safeMode = true;
        }

        if (n != 1) {
            throw new IncorrectResultSizeDataAccessException(n + "条记录被更新，预期有且仅有1条", 1, n);
        }

    }

    @Override
    public void processAttrAnno(Object bean, AnnotatedElement fieldOrMethod, Annotation[] varAnnotations, Boolean isWrapperParamValue, ResolvableType entityAttrType, String name,
                                ResolvableType varType, Object value, Annotation opAnnotation) {

        if (isIgnore(fieldOrMethod, varAnnotations)) {
            return;
        }

        if (isPackageStartsWith(UPDATE_PACKAGE_NAME, opAnnotation)) {

            genExprAndProcess(bean, fieldOrMethod, entityAttrType, name, varType, value, isWrapperParamValue, opAnnotation, varAnnotations, (expr, holder) -> {

                Update updateOp = (opAnnotation instanceof Update) ? (Update) opAnnotation : null;

                if (updateOp != null) {

                    //设置更新的where条件
                    String whereCondition = updateOp.whereCondition();

                    if (hasText(whereCondition)) {
                        whereCondition = tryEvalExprIfHasSeplExpr(bean, value, name, whereCondition, getDaoContextValues(), getContext());
                        where(whereCondition);
                    }

                    //如果是增量更新
                    if (updateOp.incrementMode()
                            //去除成对的小括号
                            && hasText(expr = ExprUtils.trimParenthesesPair(expr))
                            && expr.contains("=")) {

                        expr = genIncrementExpr(isNative(), updateOp.convertNullValueForIncrementMode(), name, varType.resolve(), updateOp.jsonPath(), expr, holder);
                    } else if (hasText(updateOp.jsonPath())) {
                        holder.value = wrapJsonParam(holder.value);
                        String field = aroundColumnPrefix(name);
                        String prefix = field + " = json_set(" + field + ",";
                        if (expr.startsWith(prefix)) {
                            String arguments = expr.substring(prefix.length());
                            appendJson(field, document -> "json_set(" + document + "," + arguments, holder.value);
                            return;
                        }
                    }
                }

                //设置更新的列
                setByStatement(expr, holder.value);

            });
        }

        //允许 Update 注解和其它注解同时存在

        super.processAttrAnno(bean, fieldOrMethod, varAnnotations, isWrapperParamValue, entityAttrType, name, varType, value, opAnnotation);
    }

    /**
     * 生成增量更新语句
     *
     * @param isNative
     * @param varType
     * @param expr
     * @return
     */
    protected String genIncrementExpr(boolean isNative, boolean convertNullValueForIncrementMode, String name, Class<?> varType, String jsonPath, String expr, ValueHolder<Object> holder) {

        //数据库字段的类型，必须存在更新的对象
        ResolvableType fieldType = QueryAnnotationUtil.getFieldType(entityClass, name, null);

        final Class<?> dbColumnType = fieldType != null ? fieldType.resolve() : null;

        final Supplier<StatementBuildException> exSupplier = () -> new StatementBuildException("Increment update can't support type[" + dbColumnType + "]，Only Number, String, Collection or Array");

        Assert.notNull(dbColumnType, exSupplier);

        //检查是否非法的语句
        //Assert.isTrue(expr.charAt(0) != '(',() -> new StatementBuildException("非法的语句"));

        int indexOf = expr.indexOf('=');

        final String colExpr = ExprUtils.trimParenthesesPair(expr.substring(0, indexOf));
        final String paramExpr = ExprUtils.trimParenthesesPair(expr.substring(indexOf + 1));

        //生成语句
        final BiFunction<String, String, String> genFunc = (fun, defaultValue) -> {

            String tempExpr = "";

            String delim = hasText(fun) ? " , " : " + ";

            if (convertNullValueForIncrementMode) {

                //SQL 条件语句 (IF, CASE WHEN,COALESCE)
                // // Case表达式是SQL标准（SQL92发行版）的一部分，并已在Oracle Database、SQL Server、 MySQL、 PostgreSQL、 IBM UDB和其他数据库服务器中实现；
                //  COALESCE函数是SQL92标准中的一部分
                // 基本上大部分的数据库都支持 COALESCE 函数，不使用 CASE 语句
//                if (true) {
                //COALESCE 简化语句
                tempExpr = colExpr + " = " + fun + "( COALESCE(" + colExpr + " , " + defaultValue + ") " + delim + " COALESCE(" + paramExpr + " , " + defaultValue + ") )";
//                } else {
//                    tempExpr = colExpr + " = " + fun + "( (" + new Case().when(colExpr + " IS NULL ", defaultValue).elseExpr(colExpr)
//                            + ") " + delim + " (" + new Case().when(paramExpr + " IS NULL ", defaultValue).elseExpr(paramExpr) + ") )";
//                    双份的参数
//                    holder.value = new Object[]{holder.value, holder.value};
//                }

            } else {
                //QL:
                tempExpr = colExpr + " = " + fun + "(" + colExpr + delim + paramExpr + ")";
            }

            return tempExpr;
        };

        //如果是数字
        if (Number.class.isAssignableFrom(dbColumnType)) {
            expr = genFunc.apply("", "0");
        } else if (CharSequence.class.isAssignableFrom(dbColumnType)) {
            //字符串相加 使用 CONCAT 函数
            expr = genFunc.apply("CONCAT", "''");
        } else if (Collection.class.isAssignableFrom(dbColumnType) || dbColumnType.isArray()) {

            //json array append
            List<PrimitiveValueWrapper<?>> pList = flattenJsonArrayValues(holder.value);

            holder.value = pList.size() == 1 ? pList.get(0) : pList;

            expr = colExpr + " = " + JsonExprSupport.jsonArrayAppendExpr(
                    (convertNullValueForIncrementMode ? "COALESCE(" + colExpr + " , " + JsonExprSupport.jsonArrayExpr() + ")" : colExpr)
                    , hasText(jsonPath) ? jsonPath.trim() : "$"
                    , String.join(", ", pList.stream().map(item -> paramExpr).toList()));

            //允许为空
            if (pList.isEmpty()) {
                expr = "";
            }

        } else {
            throw exSupplier.get();
        }

        return expr;
    }
}
