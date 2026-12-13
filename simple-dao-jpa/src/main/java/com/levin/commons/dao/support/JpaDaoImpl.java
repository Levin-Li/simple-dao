package com.levin.commons.dao.support;

import com.levin.commons.dao.*;
import com.levin.commons.dao.annotation.misc.PrimitiveValue;
import com.levin.commons.dao.domain.EditableObject;
import com.levin.commons.dao.domain.MultiTenantObject;
import com.levin.commons.dao.domain.OrganizedObject;
import com.levin.commons.dao.domain.TreeObject;
import com.levin.commons.dao.exception.DaoAnnotationException;
import com.levin.commons.dao.exception.DaoSecurityException;
import com.levin.commons.dao.exception.DaoUniqueConstraintBizException;
import com.levin.commons.dao.util.ObjectUtil;
import com.levin.commons.dao.util.QLUtils;
import com.levin.commons.dao.util.QueryAnnotationUtil;
import com.levin.commons.service.support.ContextHolder;
import com.levin.commons.service.support.SimpleEventBus;
import com.levin.commons.utils.ExceptionUtils;
import com.alibaba.fastjson2.JSON;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.SneakyThrows;
import lombok.experimental.Accessors;
import org.hibernate.annotations.JdbcType;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.boot.model.naming.Identifier;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.type.BasicType;
import org.hibernate.query.TypedParameterValue;
import org.hibernate.type.SqlTypes;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.hibernate.autoconfigure.HibernateProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.core.ResolvableType;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.format.support.FormattingConversionService;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.orm.jpa.EntityManagerFactoryUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.*;

import jakarta.annotation.PostConstruct;
import jakarta.persistence.*;
import jakarta.persistence.Parameter;
import jakarta.persistence.metamodel.EntityType;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotNull;

import java.lang.annotation.Annotation;
import java.lang.reflect.*;
import java.sql.SQLSyntaxErrorException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.levin.commons.dao.util.QueryAnnotationUtil.*;
import static com.levin.commons.dao.util.QueryAnnotationUtil.expandAndFilterNull;


/**
 * JPA实体状态
 * 1. new/transient
 * 新建的对象，或者是说这个对象没有加入到持久化上下文当中。
 * 2 managed
 * 对象存在持久化上下文中
 * 3 detach
 * 对象脱离了持久化上下文
 * <p/>
 * <p/>
 * <p/>
 * <p/>
 * 1.persist(Object entity)方法
 * 这个方法把一个实体加入持久化上下文中，也就是缓存中，在事务提交或者调用flush()方法的时候，把这个实体保存到数据库中（执行insert语句），如果实体已存在，则抛出EntityExistsException异常，缓存则不存在了。
 * <p/>
 * 2.find(Class<T> entityClass,Object primaryObject)
 * 根据主键从数据库中查询一个实体，这个方法首先从缓存中去查找，如果找不到，就从数据库中去找，并把它加入到缓存中。
 * 3.merge(T object)
 * 把一个对象加入到当前的持久化上下文中，就是把一个对象从detach转变为managed，并返回这个对象。当一个对象设置了主键，并调用此方法，就会从数据库中根据主键查找到该对象把它放到持久化上下文中，当事物提交的时候，如果对象发生了改变，更新该对象的改变到数据库中，如果对象没有改变，则什么也不做，如果对象没有设置主键，则插入该对象到数据库中。
 * 4.remove(Object entity)
 * 根据主键从数据库中删除一个对象，这个对象的状态必须是managed，否则会抛出IllegalArgumentException,在一个事务中删除一个对象,假如实体管理器对象为em,
 * em.remove(em.merge(entity)),如果直接调用em.remove(entity);会抛出异常
 * IllegalArgumentException。
 * <p/>
 * <p/>
 * public void persist(Object entity)
 * persist 方法可以将实例转换为 managed( 托管 ) 状态。在调用 flush() 方法或提交事物后，实例将会被插入到数据库中。
 * <p/>
 * <p/>
 * <p/>
 * 对不同状态下的实例 A ， persist 会产生以下操作 :
 * <p/>
 * 1.       如果 A 是一个 new 状态的实体，它将会转为 managed 状态；
 * <p/>
 * 2.       如果 A 是一个 managed 状态的实体，它的状态不会发生任何改变。但是系统仍会在数据库执行 INSERT 操作；
 * <p/>
 * 3.       如果 A 是一个 removed( 删除 ) 状态的实体，它将会转换为受控状态；
 * <p/>
 * 4.       如果 A 是一个 detached( 分离 ) 状态的实体，该方法会抛出 IllegalArgumentException 异常，具体异常根据不同的 JPA 实现有关。
 * <p/>
 * public void merge(Object entity)
 * merge 方法的主要作用是将用户对一个 detached 状态实体的修改进行归档，归档后将产生一个新的 managed 状态对象。
 * <p/>
 * <p/>
 * <p/>
 * 对不同状态下的实例 A ， merge 会产生以下操作 :
 * <p/>
 * 1.       如果 A 是一个 detached 状态的实体，该方法会将 A 的修改提交到数据库，并返回一个新的 managed 状态的实例 A2 ；
 * <p/>
 * 2.       如果 A 是一个 new 状态的实体，该方法会产生一个根据 A 产生的 managed 状态实体 A2 ;
 * <p/>
 * 3.       如果 A 是一个 managed 状态的实体，它的状态不会发生任何改变。但是系统仍会在数据库执行 UPDATE 操作；
 * <p/>
 * 4.       如果 A 是一个 removed 状态的实体，该方法会抛出 IllegalArgumentException 异常。
 * <p/>
 * public void refresh(Object entity)
 * refresh 方法可以保证当前的实例与数据库中的实例的内容一致。
 * <p/>
 * <p/>
 * <p/>
 * 对不同状态下的实例 A ， refresh 会产生以下操作 :
 * <p/>
 * 1.       如果 A 是一个 new 状态的实例，不会发生任何操作，但有可能会抛出异常，具体情况根据不同 JPA 实现有关；
 * <p/>
 * 2.       如果 A 是一个 managed 状态的实例，它的属性将会和数据库中的数据同步；
 * <p/>
 * 3.       如果 A 是一个 removed 状态的实例，不会发生任何操作 ;
 * <p/>
 * 4.       如果 A 是一个 detached 状态的实体，该方法将会抛出异常。
 * <p/>
 * public void remove(Object entity)
 * remove 方法可以将实体转换为 removed 状态，并且在调用 flush() 方法或提交事物后删除数据库中的数据。
 * <p/>
 * <p/>
 * <p/>
 * 对不同状态下的实例 A ， remove 会产生以下操作 :
 * <p/>
 * 1.       如果 A 是一个 new 状态的实例， A 的状态不会发生任何改变，但系统仍会在数据库中执行 DELETE 语句；
 * <p/>
 * 2.       如果 A 是一个 managed 状态的实例，它的状态会转换为 removed ；
 * <p/>
 * 3.       如果 A 是一个 removed 状态的实例，不会发生任何操作 ;
 * <p/>
 * 4.       如果 A 是一个 detached 状态的实体，该方法将会抛出异常。
 */

//@ConditionalOnBean({EntityManagerFactory.class})
//@Repository
//@Transactional
public class JpaDaoImpl
        extends AbstractDaoFactory
        implements JpaDao, ApplicationContextAware {

    private static final Logger logger = LoggerFactory.getLogger(JpaDaoImpl.class);
    private final String hibernateVersion;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private EntityManager defaultEntityManager;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired(required = false)
    private ParameterNameDiscoverer parameterNameDiscoverer;

    @Autowired(required = false)
    private Validator validator;

//    @Autowired(required = false)
//    private DaoEventBus daoEventBus;

    private ApplicationContext applicationContext;

    @Autowired(required = false)
    private FormattingConversionService formattingConversionService;

    @Value("${com.levin.commons.dao.param.placeholder:#{T(com.levin.commons.dao.JpaDao).DEFAULT_JPQL_PARAM_PLACEHOLDER}}")
    private String paramPlaceholder = JpaDao.DEFAULT_JPQL_PARAM_PLACEHOLDER;

    @Value("${com.levin.commons.dao.safeModeMaxLimit:2000}")
    private int safeModeMaxLimit = 2000;

    private static final ThreadLocal<Integer> safeModeMaxLimitThreadLocal = new ThreadLocal<>();

    @Autowired
    private HibernateProperties hibernateProperties;

    private static final Map<String, Collection<UniqueField>> uniqueFieldMap = new ConcurrentHashMap<>();

    //注意这个是数据库的函数支持缓存，不能静态化
    private final Map<String, Boolean> funSupportMap = new ConcurrentHashMap<>();

    private static final Map<String, String> idAttrNames = new ConcurrentHashMap<>();

    private static final Map<String, Object> idFields = new ConcurrentHashMap<>(256);

    private static final ContextHolder<String, Object> autoFlushThreadContext = ContextHolder.buildThreadContext(true);

    private final DeepCopier deepCopier = this::copy;

    private final String AUTO_FLUSH = getClass().getName() + ".session.flush_" + hashCode();

    private final String AUTO_CLEAR = getClass().getName() + ".session.clear_" + hashCode();

    @Data
    @Accessors(chain = true)
    static class UniqueField {

        Unique unique;

        UniqueConstraint constraint;

        String group;
        String key;
        String title;

        final Set<Field> fieldList = new LinkedHashSet<>(3);

        UniqueField addField(Field field, String title) {

            if (!fieldList.contains(field)) {
                fieldList.add(field);
            }

            if (StringUtils.hasText(title)) {
                this.title = title;
            }

            return this;
        }

        UniqueField finish() {

            fieldList.forEach(field -> field.setAccessible(true));

            key = fieldList.stream().filter(Objects::nonNull).map(Field::getName).sorted().collect(Collectors.joining(","));

            if (!StringUtils.hasText(title)) {
                title = fieldList.stream().map(JpaDaoImpl::getDesc).filter(Objects::nonNull).collect(Collectors.joining("+"));
            }

            return this;
        }

        @Override
        public boolean equals(Object obj) {

            // 检查是否是同一个对象
            if (this == obj) {
                return true;
            }

            // 检查传入的对象是否是 UniqueField 的实例
            if (!(obj instanceof UniqueField)) {
                return false;
            }

            // 获取当前对象的 fieldList 中非空字段的名称，并存储到 names 列表中
            //
            String names = fieldList.stream().filter(Objects::nonNull).map(Field::getName).sorted().collect(Collectors.joining(","));

            // 获取传入对象的 fieldList 中非空字段的名称，并存储到 names2 列表中
            String names2 = ((UniqueField) obj).fieldList.stream().filter(Objects::nonNull).map(Field::getName).sorted().collect(Collectors.joining(","));

            // 如果 names 和 names2 列表都为空，则两个对象相等，返回 true；否则返回 false
            return names.equals(names2);
        }

        @Override
        public int hashCode() {
            return Objects.hash(fieldList);
        }

        @Override
        public String toString() {
            return key + ":" + title;
        }

    }

    @Data
    @Accessors(chain = true)
    private static class TRS<T> implements RS<T> {
        long totals;
        List<T> resultList;
    }

    static {

        DaoContext.setEntityClassFieldNullableTestFun(field -> {
            Column column = field.getAnnotation(Column.class);
            return column == null || column.nullable();
        }, true);

        DaoContext.setEntityClassTestFun(type -> type.isAnnotationPresent(Entity.class) || type.isAnnotationPresent(MappedSuperclass.class), true);
    }

    public JpaDaoImpl() {
        hibernateVersion = getHibernateVersion();
    }

    @PostConstruct
    public void init() {

        entityManagerFactory.getMetamodel().getEntities().forEach(entityType -> {

            Class<?> entityClass = entityType.getJavaType();

            //加载缓存
            getTableName(entityClass);

            //加载缓存
            getColumnName(entityClass, "id");

        });

        logger.info("jpa dao init.");
    }


    public static String getHibernateVersion() {

        String version = org.hibernate.Version.getVersionString();

        return version;
    }

    @Override
    public boolean isJpa() {
        return true;
    }

    @Override
    public int getSafeModeMaxLimit() {
        Integer limit = safeModeMaxLimitThreadLocal.get();
        return limit != null ? limit : safeModeMaxLimit;
    }

    @Override
    public void setCurrentThreadMaxLimit(Integer maxLimit) {
        if (maxLimit == null) {
            safeModeMaxLimitThreadLocal.remove();
        } else {
            safeModeMaxLimitThreadLocal.set(maxLimit);
        }
    }

    public EntityManagerFactory getEntityManagerFactory() {
        return entityManagerFactory;
    }

    public EntityManager getDefaultEntityManager() {
        return defaultEntityManager;
    }

    @Override
    public PlatformTransactionManager getTransactionManager() {
        return transactionManager;
    }

    @Override
    public void setApplicationContext(ApplicationContext applicationContext) throws BeansException {
        this.applicationContext = applicationContext;
    }

    @Override
    public ParameterNameDiscoverer getParameterNameDiscoverer() {
        return parameterNameDiscoverer;
    }

    @Override
    public void setParameterNameDiscoverer(ParameterNameDiscoverer parameterNameDiscoverer) {
        this.parameterNameDiscoverer = parameterNameDiscoverer;
    }

    @PostConstruct
    public void initCheck() {

        if (logger.isDebugEnabled()) {
            logger.debug("emf:" + entityManagerFactory + ",em:" + defaultEntityManager + ",tm:" + transactionManager);
        }

        if (parameterNameDiscoverer == null) {
            parameterNameDiscoverer = new MethodParameterNameDiscoverer();
        }

        if (defaultEntityManager == null
                && entityManagerFactory != null) {
            defaultEntityManager = entityManagerFactory.createEntityManager();
        }

        if (defaultEntityManager == null || entityManagerFactory == null) {
            throw new IllegalStateException("entityManager or entityManagerFactory must be set");
        }

    }


    @Override
    public boolean hasPrimitiveAnnotation(Annotation... varAnnotations) {

        if (varAnnotations == null) {
            return false;
        }

        return Stream.of(varAnnotations)
                .filter(Objects::nonNull).anyMatch(a ->
                        Stream.of(org.hibernate.annotations.Type.class, Convert.class, Converts.class, Embedded.class, JdbcTypeCode.class, JdbcType.class, EmbeddedId.class, PrimitiveValue.class, Id.class, MapsId.class, Lob.class)
                                .anyMatch(t -> t == a.annotationType())
                );
    }

    @SneakyThrows
    @Override
    public PhysicalNamingStrategy getNamingStrategy() {

        PhysicalNamingStrategy namingStrategy = DaoContext.getValue(PhysicalNamingStrategy.class.getName(), null);

        if (namingStrategy == null && hibernateProperties.getNaming() != null) {

            String physicalStrategy = hibernateProperties.getNaming().getPhysicalStrategy();

            if (!StringUtils.hasText(physicalStrategy)) {
                physicalStrategy = EntityNamingStrategy.class.getName();
            }

            Class<?> aClass = ClassUtils.forName(physicalStrategy, this.getClass().getClassLoader());

            namingStrategy = new PhysicalNamingStrategy() {

                final Map<String, String> columnNameMapCaches = new ConcurrentHashMap<>();

                org.hibernate.boot.model.naming.PhysicalNamingStrategy springPhysicalNamingStrategy = (org.hibernate.boot.model.naming.PhysicalNamingStrategy) BeanUtils.instantiateClass(aClass);

                @Override
                public String toPhysicalTableName(String name, Object jdbcEnvironment) {
                    return springPhysicalNamingStrategy.toPhysicalTableName(Identifier.toIdentifier(name), null).getText();
                }

                @Override
                public String toPhysicalColumnName(String name, Object jdbcEnvironment) {

                    String newName = columnNameMapCaches.get(name);

                    if (!StringUtils.hasText(newName)) {
                        newName = springPhysicalNamingStrategy.toPhysicalColumnName(Identifier.toIdentifier(name), null).getText();
                        columnNameMapCaches.put(name, newName);
                    }

                    return newName;
                }
            };

            DaoContext.setGlobalValue(PhysicalNamingStrategy.class.getName(), namingStrategy);

        }

        return namingStrategy;
    }

    public <V> V getThreadVar(String key, V defaultValue) {
        return autoFlushThreadContext.getOrDefault(key, defaultValue);
    }

    @Override
    public Validator getValidator() {
        return validator;
    }

    @Override
    public JpaDao setParamPlaceholder(String paramPlaceholder) {

        this.paramPlaceholder = paramPlaceholder;

        return this;
    }

    @Override
    public DeepCopier getDeepCopier() {
        return deepCopier;
    }

    /**
     * 强制让对象脱管
     *
     * @param object
     */
    @Override
    public JpaDao detach(Object object) {

        if (object != null) {
            try {
                getEntityManager().detach(object);
            } catch (IllegalArgumentException e) {
                logger.warn("detach entity object " + e.getLocalizedMessage());
            }
        }

        return this;
    }

    @Override
    public JpaDao clearSessionCache() {

        getEntityManager().clear();

        return this;
    }

    @Override
    public EntityManager getEntityManager() {

        if (defaultEntityManager != null) {
            return defaultEntityManager;
        }

        if (entityManagerFactory != null) {

            logger.info("默认实体管理器没有注入，将使用entityManagerFactory创建");

            EntityManager em = EntityManagerFactoryUtils.getTransactionalEntityManager(entityManagerFactory);

            if (em == null) {
                em = entityManagerFactory.createEntityManager();
            }

            return em;
        }

        throw new IllegalStateException("can't find entityManager instance");
    }

    /**
     * 为了兼容 JPA 和 普通 SQL 方式混用问题, 在发生更新后，立刻发送语句
     * <p>
     * 会带来性能问题
     *
     * @param em
     */
    protected void tryAutoFlushAndDetachAfterUpdate(EntityManager em, boolean isFlush, boolean isClear, Object entity) {

        //是否自动发送语句，默认先发送语句
        if (DaoContext.isAutoFlushAndClearBeforeQuery(true)
                && em.isJoinedToTransaction()) {

            if (isFlush) {
                //em.flush();
                //需要去FLUSH
                logger.debug("*** tryAutoFlushAndDetachAfterUpdate AUTO_FLUSH");
                autoFlushThreadContext.put(AUTO_FLUSH, true);
            }

            if (isClear) {
                // em.clear();
                //需要去 CLEAR
                logger.debug("*** tryAutoFlushAndDetachAfterUpdate AUTO_CLEAR");
                autoFlushThreadContext.put(AUTO_CLEAR, true);
            } else if (entity != null && em.contains(entity)) {
                em.detach(entity);
            }

        }
    }


    /**
     * 为了确保查询数据的正确性，在查询前自动清楚缓存
     * <p>
     * 当通过 update 语句更新，并且更新记录数大于 0 时，表示数据库被实际变更，则自动 flush，并且清除 session 缓存
     *
     * @param em
     */
    protected void autoFlushAndClearBeforeQuery(EntityManager em) {

        if (DaoContext.isAutoFlushAndClearBeforeQuery(true)
                && em.isJoinedToTransaction()) {

            if (autoFlushThreadContext.getOrDefault(AUTO_FLUSH, false)) {
                try {
                    logger.debug("*** autoFlushAndClearBeforeQuery AUTO_FLUSH ...");
                    em.flush();
                } finally {
                    autoFlushThreadContext.put(AUTO_FLUSH, false);
                }
            }

            if (autoFlushThreadContext.getOrDefault(AUTO_CLEAR, false)) {
                try {
                    logger.debug("*** autoFlushAndClearBeforeQuery AUTO_CLEAR ...");
                    em.clear();
                } finally {
                    autoFlushThreadContext.put(AUTO_CLEAR, false);
                }
            }

        }
    }

//    /**
//     * 检查访问级别
//     * 暂不实现
//     *
//     * @param entity
//     */
//    void checkAccessLevel(Object entity, EntityOption.AccessLevel accessLevel) {
//        EntityOption entityOption = entity.getClass().getAnnotation(EntityOption.class);
//
//        if (entityOption != null) {
//
//        }
//    }

    protected <E> E tryConvertToEntityObject(Object entityOrDto, boolean isInitPrePersistMethod) {

        if (entityOrDto == null) {
            throw new PersistenceException("persist object is null");
        }

        //如果不是实体类
        Class<?> entityOrDtoClass = entityOrDto.getClass();

        //如果是实体类，不做处理
        if (entityOrDtoClass.isAnnotationPresent(Entity.class)) {
            return (E) entityOrDto;
        }

        TargetOption targetOption = AnnotatedElementUtils.findMergedAnnotation(entityOrDtoClass, TargetOption.class);

        //如果没有指定实体类，不做处理
        if (targetOption == null) {
            return (E) entityOrDto;
        }

        Class<?> entityClass = targetOption.entityClass();

        //如果不是有效的实体类，不做处理
        if (!isValidClass(entityClass)) {
            return (E) entityOrDto;
        }

        //执行初始化方法
        com.levin.commons.utils.ClassUtils.invokePostConstructMethod(entityOrDto);

        if (isInitPrePersistMethod) {
            //执行初始化方法
            com.levin.commons.utils.ClassUtils.invokeMethodByAnnotationTag(entityOrDto, false, PrePersist.class);
        }

        //                if (countByQueryObj(entityOrDto) > 0) {
        //                    throw new org.springframework.dao.DataIntegrityViolationException("数据已经存在");
        //                }

        Object old = entityOrDto;

        // 1、获取实体对象，需要注入的属性
        String[] daoInjectAttrs = QueryAnnotationUtil.getDaoInjectAttrs(entityClass);

        //2、不拷贝注入属性
        entityOrDto = copy(entityOrDto, BeanUtils.instantiateClass(entityClass), 3, daoInjectAttrs);

        if (daoInjectAttrs != null
                && daoInjectAttrs.length > 0) {
            //3、注入变量,需要注入的变量
            DaoContext.injectValues(entityOrDto, old);
        }

        //新对象初始化参数
        com.levin.commons.utils.ClassUtils.invokePostConstructMethod(entityOrDto);

        return (E) entityOrDto;
    }

    @Transactional
    public List<Object> batchCreate(List<Object> entityOrDtoList) {

        List<Object> result = new ArrayList<>(entityOrDtoList.size());

        entityOrDtoList.forEach(data -> result.add(create(data)));

        return result;
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<Object> batchCreate(List<Object> entityOrDtoList, int commitBatchSize) {

        if (commitBatchSize < 1) {
            commitBatchSize = 512;
        } else if (commitBatchSize > 512 * 10) {
            commitBatchSize = 5120;
        }

        if (entityOrDtoList.size() < commitBatchSize) {
            getDao().batchCreate(entityOrDtoList);
        } else {

            final List<Object> tempList = new ArrayList<>(commitBatchSize);

            for (Object data : entityOrDtoList) {

                tempList.add(data);
                //如果批次满
                if (tempList.size() == commitBatchSize) {
                    getDao().batchCreate(tempList);
                    tempList.clear();
                }
            }

            if (!tempList.isEmpty()) {
                getDao().batchCreate(tempList);
                tempList.clear();
            }

        }

        return entityOrDtoList;
    }

    private Class<?> mandatoryEntityType(Object entity) {
        return entity instanceof org.hibernate.proxy.HibernateProxy
                ? ((org.hibernate.proxy.HibernateProxy) entity).getHibernateLazyInitializer().getPersistentClass()
                : ClassUtils.getUserClass(entity);
    }

    private void rejectScopedDirectWrite(Object entity, EntityOption.Action action) {
        if (!MandatoryConditions.resolve(mandatoryEntityType(entity), action).isUnrestricted())
            throw new DaoSecurityException("Scoped entity requires conditional UPDATE/DELETE; direct entity write is unsupported");
    }

    private void checkMandatoryCreate(Object entity) {
        Class<?> type = mandatoryEntityType(entity);
        MandatoryCondition condition = MandatoryConditions.resolve(type, EntityOption.Action.Create);
        if (condition.isUnrestricted()) return;
        if (!condition.isDenied()) {
            org.springframework.beans.BeanWrapper bean = org.springframework.beans.PropertyAccessorFactory.forBeanPropertyAccess(entity);
            for (Map<String, List<?>> branch : condition.getBranches()) {
                boolean allowed = true;
                for (Map.Entry<String, List<?>> entry : branch.entrySet()) {
                    Object value;
                    Field field = ReflectionUtils.findField(type, entry.getKey());
                    if (field == null)
                        throw new DaoSecurityException("Mandatory scope property does not exist: " + entry.getKey());
                    Class<?> fieldType = org.springframework.util.ClassUtils.resolvePrimitiveIfNecessary(field.getType());
                    boolean jsonArray = field.isAnnotationPresent(MandatoryJsonStringArray.class)
                            && java.util.List.class.isAssignableFrom(fieldType)
                            && ResolvableType.forField(field).getGeneric(0).resolve() == String.class;
                    if (!jsonArray && fieldType != String.class && fieldType != Integer.class
                            && fieldType != Long.class && !fieldType.isEnum())
                        throw new DaoSecurityException("Mandatory scope property type is unsupported: " + entry.getKey());
                    if (entry.getValue().stream().anyMatch(item ->
                            jsonArray ? !(item instanceof String) : !fieldType.isInstance(item)))
                        throw new DaoSecurityException("Mandatory scope value type mismatch: " + entry.getKey());
                    if (bean.isReadableProperty(entry.getKey())) value = bean.getPropertyValue(entry.getKey());
                    else { ReflectionUtils.makeAccessible(field); value = ReflectionUtils.getField(field, entity); }
                    if (jsonArray) {
                        if (!(value instanceof List<?>) || ((List<?>) value).isEmpty()
                                || ((List<?>) value).stream().anyMatch(item ->
                                !(item instanceof String) || !entry.getValue().contains(item))) {
                            allowed = false;
                            break;
                        }
                    } else if (!entry.getValue().contains(value)) { allowed = false; break; }
                }
                if (allowed) return;
            }
        }
        throw new DaoSecurityException("Entity values are outside mandatory create scope");
    }

    @Override
    @Transactional
    public <E> E create(Object entityOrDto, boolean isCheckUniqueValue) {

        E entity = tryConvertToEntityObject(entityOrDto, true);
        checkMandatoryCreate(entity);

        if (isCheckUniqueValue) {
            //查询重复
            checkUniqueEntity(entity);
        }

        if (entity instanceof MultiTenantObject) {

        }

//        checkAccessLevel(entity, EntityOption.AccessLevel.Creatable);
        //如果有ID对象，将会抛出异常
        EntityManager em = getEntityManager();
        if (em.contains(entity)) rejectScopedDirectWrite(entity, EntityOption.Action.Update);

        try {
            em.persist(entity);
        } catch (EntityExistsException ex) {
            rejectScopedDirectWrite(entity, EntityOption.Action.Update);

            if (getEntityId(entity) != null) {
                entity = em.merge(entity);
            } else {
                throw ex;
            }

            // tryAutoFlushAndDetachAfterUpdate(em, entity);
        }

//        if (daoEventBus != null) {
//            daoEventBus.sendEvent(entity.getClass().getName(), new EntityEvent(EntityOption.Action.Create, entity));
//        }

        return entity;
    }

    @Override
    @Transactional(rollbackFor = {PersistenceException.class})
    public <E> E save(Object entityOrDto, boolean isCheckUniqueValue) {

        E entity = tryConvertToEntityObject(entityOrDto, true);
        rejectScopedDirectWrite(entity, EntityOption.Action.Update);

        //简单检查树形对象,防止循环
        if (entity instanceof TreeObject) {
            TreeObject<?, ?> treeObject = (TreeObject<?, ?>) entity;

            Assert.isTrue(!entity.equals(treeObject.getParent()), "parent attr can't set self object");
            Assert.isTrue(!(treeObject.getParentId() != null && treeObject.getParentId().equals(treeObject.getId())), "parentId attr can't set self object");
        }

        EntityManager em = getEntityManager();

        boolean mergeOk = false;

        try {
            //如果是一个 removed 状态的实体，该方法会抛出 IllegalArgumentException 异常。

            Object entityId = getEntityId(entity);

            if (entityId != null) {
//                checkAccessLevel(entity, EntityOption.AccessLevel.Writeable);

                if (isCheckUniqueValue) {
                    checkUniqueEntity(entity);
                }

                entity = em.merge(entity);

                // tryAutoFlushAndDetachAfterUpdate(em, entity);
                mergeOk = true;
            }

        } catch (IllegalArgumentException e) {
            //不做异常处理尝试使用persist进行保存
        } catch (EntityNotFoundException e) {
            //不做异常处理尝试使用，persist进行保存
        }

        if (!mergeOk) {

            //removed 状态的实体，persist可以处理
//            checkAccessLevel(entity, EntityOption.AccessLevel.Creatable);
            if (isCheckUniqueValue) {
                checkUniqueEntity(entity);
            }

            em.persist(entity);
        }

//        if (daoEventBus != null) {
//            daoEventBus.sendEvent(entity.getClass().getName(), new EntityEvent(EntityOption.Action.Create, entity));
//        }

        return entity;
    }

    /**
     * 唯一约束检查
     *
     * @param entityOrDto
     */
    protected void checkUniqueEntity(Object entityOrDto) {

        //默认不检查，否则耗费性能
        findUniqueEntityId(entityOrDto, null, (id, info) -> {
            throw new DaoUniqueConstraintBizException("[" + info + "]已经存在");
        });

    }


    @Override
    @Transactional(rollbackFor = PersistenceException.class)
    public void delete(Object entity) {
        if (entity != null) rejectScopedDirectWrite(entity, EntityOption.Action.Delete);

        EntityManager em = getEntityManager();

        if (entity != null && !em.contains(entity)) {
            entity = em.find(entity.getClass(), getEntityId(entity));
        }

        if (entity != null) {
//            checkAccessLevel(entity, EntityOption.AccessLevel.Deletable);
            em.remove(entity);
            //tryAutoFlushAndDetachAfterUpdate(em, null);
        }
    }

    @Override
    public boolean deleteById(Class entityClass, Object id) {
        if (!MandatoryConditions.resolve(entityClass, EntityOption.Action.Delete).isUnrestricted()) {
            if (id == null) return false;
            DeleteDao<?> deleteDao = deleteFrom(entityClass);
            deleteDao.eq(getEntityIdAttrName(entityClass), id);
            return deleteDao.delete() > 0;
        }

//        if (id != null) {
//            checkAccessLevel(entityClass, EntityOption.AccessLevel.Deletable);
//        }

        return update("delete from " + entityClass.getName()
                + " where " + getEntityIdAttrName(entityClass) + " = " + getParamPlaceholder(false), id) > 0;
    }

    @Override
    public int updateByQueryObj(Object... queryObjs) {
        return newDao(UpdateDao.class, queryObjs).update();
    }

    @Override
    public boolean singleUpdateByQueryObj(Object... queryObjs) {
        return newDao(UpdateDao.class, queryObjs).singleUpdate();
    }

    @Override
    public void uniqueUpdateByQueryObj(Object... queryObjs) {
        newDao(UpdateDao.class, queryObjs).uniqueUpdate();
    }

    @Override
    public int deleteByQueryObj(Object... queryObjs) {
        return newDao(DeleteDao.class, queryObjs).delete();
    }

    @Override
    public boolean singleDeleteByQueryObj(Object... queryObjs) {
        return newDao(DeleteDao.class, queryObjs).singleDelete();
    }

    @Override
    public void uniqueDeleteByQueryObj(Object... queryObjs) {
        newDao(DeleteDao.class, queryObjs).uniqueDelete();
    }

    /**
     * 替换默认的占位符
     * <p>
     * hibernate 要去
     *
     * @param sql
     * @return
     */
    public String replacePlaceholder(boolean isNative, String sql) {

        String placeholder = this.getParamPlaceholder(isNative).trim();

        //如果JDBC 是一样的，就不做处理
        if (MiniDao.DEFAULT_JDBC_PARAM_PLACEHOLDER.trim().equals(placeholder)) {
            return sql;
        }

        return QLUtils.replaceParamPlaceholder(sql, placeholder, getParamStartIndex(isNative), "?", null);
    }

    protected void checkLimit(int count) {

        //如果小于 0 则不做任何限制
        if (this.getSafeModeMaxLimit() <= 0) {
            return;
        }

        if (count < 1 || count > this.getSafeModeMaxLimit()) {
            throw new DaoSecurityException("no limit or limit over " + getSafeModeMaxLimit());
        }
    }

    @Override
    @Transactional(rollbackFor = PersistenceException.class)
    public int update(boolean isNative, int start, int count, String statement, Object... paramValues) {

        checkLimit(count);

        List paramValueList = flattenParams(null, paramValues);

        if (!paramValueList.isEmpty()) {
            statement = replacePlaceholder(isNative, statement);
        }

        if (logger.isDebugEnabled()) {
            logger.debug("Jpa Ql:[" + statement + "], Param placeholder:" + getParamPlaceholder(isNative)
                    + ", native: " + isNative + ", limits :" + start + "," + count
                    + " , StartIndex: " + getParamStartIndex(isNative) + " , Params:" + paramValueList);
        }

        EntityManager em = getEntityManager();

        Query query = isNative ? em.createNativeQuery(statement) : em.createQuery(statement);

        setParams(isNative, getParamStartIndex(isNative), query, paramValueList);

        setRange(query, start, count);

        int n = query.executeUpdate();

        //非常重要
        //当通过 update 语句更新，并且更新记录数大于 0 时，表示数据库被实际变更，则自动 flush，并且清除 session 缓存
        tryAutoFlushAndDetachAfterUpdate(em, n > 0, n > 0, null);

        return n;
    }

    @Override
    public void flush() {
        getDefaultEntityManager().flush();
    }

    @Override
    public <T> T find(Class<T> entityClass, Object id) {
        if (!MandatoryConditions.resolve(entityClass, EntityOption.Action.Read).isUnrestricted()) {
            if (id == null) return null;
            return selectFrom(entityClass).eq(getEntityIdAttrName(entityClass), id).findOne();
        }

        EntityManager em = getEntityManager();

        //如果当前有事务，发送语句，在清除缓存，以保证数据正确加载
        autoFlushAndClearBeforeQuery(em);

        return em.find(entityClass, id);
    }


    @Override
    public <ID> ID getEntityId(Object entity) {

        Class<?> entityClass = entity.getClass();

        String idAttrName = getEntityIdAttrName(entityClass);

        if (!StringUtils.hasText(idAttrName)) {
            throw new IllegalArgumentException("class " + entityClass.getName() + " is not a jpa entity object");
        }

        Object fieldOrMethod = getFieldOrMethodByName(entityClass, idAttrName);

        Exception ex = null;

        if (fieldOrMethod instanceof Field) {
            try {
                return (ID) ((Field) fieldOrMethod).get(entity);
            } catch (Exception e) {
                ex = e;
            }
        } else if (fieldOrMethod instanceof Method) {
            try {
                return (ID) ((Method) fieldOrMethod).invoke(entity);
            } catch (Exception e) {
                ex = e;
            }
        }

        throw new IllegalArgumentException("class " + entityClass.getName() + " can't get property '" + idAttrName + "' value", ex);

    }

    /**
     * @param entityClass
     * @param idAttrName
     * @return
     */
    private static Object getFieldOrMethodByName(Class<?> entityClass, String idAttrName) {

        final String key = entityClass.getName() + "." + idAttrName;

        Object fieldOrMethod = idFields.get(key);


        if (fieldOrMethod == null) {
            String mName = "get" + Character.toUpperCase(idAttrName.charAt(0)) + idAttrName.substring(1);
            fieldOrMethod = ReflectionUtils.findMethod(entityClass, mName);
            if (fieldOrMethod != null) {
                idFields.put(key, fieldOrMethod);
            }
        }

        if (fieldOrMethod == null) {
            fieldOrMethod = ReflectionUtils.findField(entityClass, idAttrName);
            if (fieldOrMethod != null) {
                ((Field) fieldOrMethod).setAccessible(true);
                idFields.put(key, fieldOrMethod);
            }
        }

        return fieldOrMethod;
    }

    static Optional<String> findFirst(String... texts) {
        return Arrays.stream(texts)
                .filter(StringUtils::hasText)
                .findFirst();
    }

    static String getDesc(Field field) {

        Class<?> fieldClass = field.getDeclaringClass();

        //特别处理，如何过多租户 或是 跨部门对象
        if ((MultiTenantObject.class.isAssignableFrom(fieldClass) && field.getName().equals("tenantId"))
                || (OrganizedObject.class.isAssignableFrom(fieldClass) && field.getName().equals("orgId"))) {
            return null;
        }

        return Optional.ofNullable(field.getAnnotation(Schema.class))
                .map(schema -> findFirst(schema.title(), schema.description()).orElse(field.getName()))
                .orElse(field.getName());
    }


    /**
     * 获取对象中指定属性名的属性值集合
     *
     * @param source    要获取属性值的对象
     * @param attrNames 属性名列表
     * @return 包含指定属性名的属性值的集合
     */
    @Override
    public List<Object> getAttrValues(Object source, List<String> attrNames) {

        if (source == null) {
            return Collections.emptyList();
        }

        return attrNames.stream()
                .map(name -> ObjectUtil.getIndexValue(source, name, false))
                .collect(Collectors.toList());

    }

    /**
     * 根据实体类获取自定义的唯一性列表
     *
     * @param entityClass 实体类
     * @return 返回唯一性列表
     */
    @Override
    public List<Unique> findEntityUniqueList(Class<?> entityClass, Predicate<Unique> filter) {
        return uniqueFieldMap.computeIfAbsent(entityClass.getName(), key -> getUniqueFields(entityClass))
                .stream().map(UniqueField::getUnique)
                .filter(Objects::nonNull)
                .filter(u -> filter == null || filter.test(u))
                .collect(Collectors.toList());
    }

    /**
     * 通过查询对象查询唯一约束的对象ID
     *
     * @param queryObj
     * @param entityClass
     * @return
     */
    @Override
    public <ID> ID findUniqueEntityId(@NotNull Object queryObj, Class<?> entityClass, BiConsumer<ID, String> onFind) {

        Assert.notNull(queryObj, "查询对象为空");

        //尝试自动获取实体类
        if (entityClass == null) {
            entityClass = queryObj.getClass();
        }

        //尝试自动获取实体类
        if (!isEntityClass(entityClass)) {

            TargetOption targetOption = AnnotatedElementUtils.findMergedAnnotation(entityClass, TargetOption.class);

            entityClass = targetOption != null ? targetOption.entityClass() : null;
        }

        Assert.isTrue(isEntityClass(entityClass), "查询目标实体未明确");

        final Class<?> finalEntityClass = entityClass;

        Collection<UniqueField> uniqueFields = uniqueFieldMap.computeIfAbsent(finalEntityClass.getName(),
                key -> getUniqueFields(finalEntityClass));

        //开始查找
        for (UniqueField uniqueField : uniqueFields) {

            ID id = findIdByUniqueField(finalEntityClass, queryObj, uniqueField);

            if (id != null) {
                if (onFind != null) {
                    onFind.accept(id, uniqueField.getTitle());
                }
                return id;
            }
        }

        return null;
    }

    @SneakyThrows
    private <ID> ID findIdByUniqueField(Class<?> entityClass, Object queryObj, UniqueField uniqueField) {

        SelectDao<?> selectDao = selectFrom(entityClass)
                .disableEmptyValueFilter()
                .select(getEntityIdAttrName(entityClass));

//        String idAttrName = getEntityIdAttrName(entityClass);
//        Object id = ObjectUtil.getValue(queryObj, idAttrName, false);
//        //增加ID不等于自己
//        if (id != null) {
//            selectDao.notEq(idAttrName, id);
//        }


        boolean hasValue = false;

        for (Field field : uniqueField.fieldList) {

            String fieldName = field.getName();

            //如果是ID属性，并且是自动生成的，可以忽略获取ID错误
            Object value = ObjectUtil.getValue(queryObj, fieldName, !field.isAnnotationPresent(GeneratedValue.class));

            //空或是字符串
            if (value == null) {

                //部分数据库支持空字符串等同于Null空值
                //@todo 考虑根据数据库类型进行优化处理
                //目前 MySql 支持空值忽略，唯一约束

                if (uniqueField.unique == null || uniqueField.unique.ignoreNull()) {
                    return null;
                } else {
                    selectDao.isNull(fieldName);
                    //只要有一个是空值，就不违反约束条件
                }

            } else if (value instanceof CharSequence) {

                final boolean ignoreEmptyStr = (uniqueField.unique == null || uniqueField.unique.ignoreEmptyStr()) && !StringUtils.hasText((CharSequence) value);

                if (ignoreEmptyStr) {
                    return null;
                }

                //裁剪空格后的NULL或是空字符串
                selectDao.eq("Trim(COALESCE(" + fieldName + ", ''))", value.toString().trim());

                hasValue = true;

            } else {
                selectDao.eq(fieldName, value);
                hasValue = true;
            }
        }

        //只要有一个不是空值，则查询
        return hasValue ? selectDao.findOne() : null;
    }

    /**
     * 根据实体类获取唯一性字段集合
     * <p>
     * 排除重复的唯一字段，同时Unique注解优先采用
     *
     * @param entityClass 实体类
     * @return 唯一性字段集合
     */
    private static Collection<UniqueField> getUniqueFields(Class<?> entityClass) {

        final List<UniqueField> uniqueFields = new ArrayList<>(3);

        Consumer<UniqueField> addUniqueField = uf -> {

            if (uf.fieldList.isEmpty()) {
                return;
            }

            //如果有注解，先移除，相同的字段时，有Unique注解的优先
            if (uf.unique != null) {
                uniqueFields.remove(uf);
            }

            uniqueFields.add(uf);
        };

        Map<String, UniqueField> groupFields = new LinkedHashMap<>();

        BiConsumer<Field, Unique> uniqueConsumer = (field, unique) -> {

            String group = unique.group();

            if (!StringUtils.hasText(group)) {
//                group = (field != null ? field.getName() : "") + "U:" + String.join(",", unique.value());
                group = "U:" + String.join(",", unique.value());
            }

            for (String column : unique.value()) {

                //如果字段
                if (StringUtils.hasText(column)) {
                    try {
                        field = getRequireField(entityClass, column.trim());
                    } catch (NoSuchFieldException e) {
                        throw new DaoAnnotationException(entityClass + field.getName() + "字段上的注解 Unique(value =" + column + ") 指定的字段不存在", e);
                    }
                }

                if (field == null) {
                    continue;
                }

                column = field.getName();


                UniqueField uniqueField = groupFields.get(group);

                if (uniqueField == null) {
                    uniqueField = new UniqueField().setUnique(unique).setGroup(group);
                    groupFields.put(group, uniqueField);
                }

                uniqueField.addField(field, unique.prompt());

            }
        };

        //查找类上是注解
        for (Unique unique : entityClass.getAnnotationsByType(Unique.class)) {
            uniqueConsumer.accept(null, unique);
        }

        for (Field field : getFieldsFromCache(entityClass)) {
            for (Unique unique : field.getAnnotationsByType(Unique.class)) {
                uniqueConsumer.accept(field, unique);
            }
        }

        //2、查找 unique 属性
        ReflectionUtils.doWithFields(entityClass, field -> {

            Boolean unique = (Boolean) Stream.of(field.getAnnotations())
                    .filter(Objects::nonNull)
                    //1、过滤出JPA 注解
                    .filter(annotation -> annotation.annotationType().getName().startsWith(Column.class.getPackage().getName()))
                    //2、读取unique属性值
                    .map(annotation -> com.levin.commons.utils.ClassUtils.getValue(annotation, "unique", false))
                    .filter(v -> v instanceof Boolean || boolean.class.isInstance(v))
                    .findFirst()
                    .orElse(null);

            if (Boolean.TRUE.equals(unique)) {
                //加入字段
                addUniqueField.accept(new UniqueField().addField(field, null));
            }

        }, field -> !Modifier.isStatic(field.getModifiers()));

        //3、获取 Jpa Table 注解定义的唯一约束
        Optional.ofNullable(entityClass.getAnnotation(Table.class))
                .map(table -> table.uniqueConstraints())
                .ifPresent(uniqueConstraints -> {
                    for (UniqueConstraint constraint : uniqueConstraints) {
                        UniqueField uniqueField = new UniqueField().setConstraint(constraint);
                        //唯一约束的列名必须和字段名相同
                        for (String column : constraint.columnNames()) {
                            try {
                                uniqueField.addField(getRequireField(entityClass, column), null);
                            } catch (NoSuchFieldException e) {
                                throw new DaoAnnotationException(entityClass + " UniqueConstraint 注解 columnNames{"
                                        + column + "} 中必须填入类的字段名而不是数据库的字段名", e);
                            }
                        }
                        addUniqueField.accept(uniqueField);
                    }
                });

        //加入
        groupFields.values().forEach(addUniqueField);

        //4、自动生成描述信息
        uniqueFields.forEach(UniqueField::finish);

        return uniqueFields;
    }

    /**
     * 获取字段
     *
     * @param entityClass
     * @param fieldNames
     * @return
     * @throws NoSuchFieldException
     */
    private static Field getRequireField(Class<?> entityClass, String... fieldNames) throws NoSuchFieldException {
        return getFieldsFromCache(entityClass)
                .stream()
                .filter(field -> Arrays.stream(fieldNames).anyMatch(n -> field.getName().equals(n)))
                .findFirst()
                .orElseThrow(() -> new NoSuchFieldException("" + Arrays.asList(fieldNames)));
    }

    /**
     * @fix 修复实体类继承时无法
     */
    @Override
    public String getEntityIdAttrName(Object entityOrClass) {

        Assert.notNull(entityOrClass, "entityOrClass is null");

        Class entityClass = null;

        if (entityOrClass instanceof Class) {
            entityClass = (Class) entityOrClass;
        } else {
            entityClass = entityOrClass.getClass();
        }

        EntityType<?> entityType = getEntityManager().getMetamodel().entity(entityClass);

        if (entityType == null) {
            throw new IllegalArgumentException("class " + entityClass.getName() + " can't find  @" + Id.class.getName() + " method or field");
        }

        return entityType.getId(entityType.getIdType().getJavaType()).getName();
    }


    /**
     * 同时提取 命名参数 和 位置参数
     *
     * @param statementFragment      JPQL 片段
     * @param outputNamedParams      接收命名参数 (:xxx)
     * @param outputPositionalParams 输出位置参数 (?)
     * @return 位置参数个数
     */
    @Override
    public Integer parseStatementFragmentParameters(String statementFragment, Set<String> outputNamedParams, Set<Integer> outputPositionalParams) {

        if (statementFragment == null || statementFragment.isBlank()) {
            return null;
        }


        int positionalParamCnt = 0;


        return positionalParamCnt;

    }


    @Override
    public <T> List<T> find(int start, int count, String statement, Object... paramValues) {
        return find(false, null, start, count, statement, paramValues);
    }


    private String toStrAndTrimMax(Object v) {

        if (v == null) {
            return "null";
        }

        String txt = v.toString();

        //如果 txt 大于 500 ,则保留前后,截去中间

        if (txt.length() > 500) {
            txt = txt.substring(0, 249) + " ... " + txt.substring(txt.length() - 250);
        }


        return txt;
    }


    /**
     * @param isNative    是否是原生查询
     * @param resultClass 可以为null(结果集将返回对象数组)，或是java.util.Map 或是具体的类
     * @param start
     * @param count
     * @param statement
     * @param paramValues 数组中的元素可以是map，数组，或是list,或值对象
     * @return
     */
    @Override
    public <T> List<T> find(boolean isNative, Class<T> resultClass, int start, int count, String statement, Object... paramValues) {
        return withQueryEntityManager(!isNative && (start > 0 || count > 0)
                        && CollectionFetchQueryPlan.mayContainFetch(statement),
                em -> executeFind(em, isNative, resultClass, start, count, statement, paramValues));
    }

    private <T> List<T> executeFind(EntityManager em, boolean isNative, Class<T> resultClass,
                                    int start, int count, String statement, Object... paramValues) {

        checkLimit(count);

        List paramValueList = flattenParams(null, paramValues);

        // String oldStatement = statement;

        if (!paramValueList.isEmpty()) {
            statement = replacePlaceholder(isNative, statement);
        }

        if (logger.isDebugEnabled()) {
            logger.debug("Select JPQL:[" + statement + "] ResultClass: " + resultClass + " , Param placeholder:" + getParamPlaceholder(isNative)
                    + ", native: " + isNative + ", limits :" + start + "," + count
                    + " , StartIndex: " + getParamStartIndex(isNative) + " , Params:" + paramValueList.stream().map(this::toStrAndTrimMax).collect(Collectors.joining(",", "[", "]")));
        }


        Query query = null;

        //@todo hibernate 5.2.17 对结果类的映射，不支持自定义的类型
        // setResultTransformer 实际使用时无法获取到字段名，也许是 hibernate bug
        // query.unwrap(SQLQuery.class).setResultTransformer(Transformers.ALIAS_TO_ENTITY_MAP);


        SessionFactoryImplementor sf = getEntityManagerFactory().unwrap(SessionFactoryImplementor.class);


        if (isNative) {
            query = (resultClass == null) ? em.createNativeQuery(statement) : em.createNativeQuery(statement, resultClass);
        } else {
            query = (resultClass == null) ? em.createQuery(statement) : em.createQuery(statement, resultClass);
        }


        //       org.hibernate.query.Query hibernateQuery = query.unwrap(org.hibernate.query.Query.class);

//        hibernateQuery.setFlushMode(FlushModeType.AUTO);

        //hibernateQuery.setHibernateFlushMode(null);

//        query.setHint("jakarta.persistence.cache.storeMode", CacheStoreMode.REFRESH);
//        query.setHint("jakarta.persistence.cache.retrieveMode", CacheRetrieveMode.BYPASS);
//        query.setHint("org.hibernate.cacheMode", "REFRESH");

        setParams(isNative, getParamStartIndex(isNative), query, paramValueList);

        if (!isNative && (start > 0 || count > 0) && CollectionFetchQueryPlan.mayContainFetch(statement)
                && containsCollectionFetch(query)) {
            return findCollectionFetchPage(em, query, statement, start, count, paramValueList);
        }

        setRange(query, start, count);

        autoFlushAndClearBeforeQuery(em);

        return (List<T>) query.getResultList();

    }

    private boolean containsCollectionFetch(Query query) {
        org.hibernate.query.sqm.tree.SqmStatement<?> sqm = query.unwrap(org.hibernate.query.spi.SqmQuery.class).getSqmStatement();
        if (!(sqm instanceof org.hibernate.query.sqm.tree.select.SqmSelectStatement)) {
            return false;
        }
        org.hibernate.query.sqm.tree.select.SqmSelectStatement<?> select =
                (org.hibernate.query.sqm.tree.select.SqmSelectStatement<?>) sqm;
        boolean collectionFetch = select.containsCollectionFetches();
        if (collectionFetch && select.getQuerySpec().getSelectClause().getSelections().size() != 1) {
            throw new IllegalArgumentException("集合抓取分页要求单个根实体结果，不能返回多项结果");
        }
        return collectionFetch;
    }

    private <R> R withQueryEntityManager(boolean multiQueryCandidate,
                                           java.util.function.Function<EntityManager, R> execution) {
        if (!multiQueryCandidate) {
            return execution.apply(getEntityManager());
        }
        if (defaultEntityManager != null) {
            if (!(defaultEntityManager instanceof org.springframework.orm.jpa.EntityManagerProxy)) {
                return execution.apply(defaultEntityManager);
            }
            EntityManager target = null;
            try {
                target = ((org.springframework.orm.jpa.EntityManagerProxy) defaultEntityManager).getTargetEntityManager();
            } catch (IllegalStateException noTransaction) {
                // Spring shared EntityManager 在事务外没有固定的实际会话。
            }
            if (target != null) {
                return execution.apply(target);
            }
        }
        EntityManager transactional = EntityManagerFactoryUtils.getTransactionalEntityManager(entityManagerFactory);
        if (transactional != null) {
            return execution.apply(transactional);
        }
        EntityManager owned = entityManagerFactory.createEntityManager();
        try {
            return execution.apply(owned);
        } finally {
            owned.close();
        }
    }

    private <T> List<T> findCollectionFetchPage(EntityManager em, Query original, String statement, int start, int count, List parameterValues) {
        CollectionFetchQueryPlan plan = CollectionFetchQueryPlan.create(
                CollectionFetchQueryParser.parse(statement), em.getMetamodel());
        Query idQuery = em.createQuery(plan.idStatement);
        bindDerivedParameters(idQuery, parameterValues);
        setRange(idQuery, start, count);
        autoFlushAndClearBeforeQuery(em);
        List<?> ids = idQuery.getResultList();
        if (ids.isEmpty()) {
            return Collections.emptyList();
        }

        String idsParameter = "__simpleDaoPageIds";
        while (hasNamedParameter(original, idsParameter)) {
            idsParameter += "_";
        }
        List<?> uniqueIds = new ArrayList<>(new LinkedHashSet<>(ids));
        Map<Object, T> entities = new HashMap<>();
        // 分批装载本页 ID，防止数据库 IN 参数数量限制；第二阶段始终没有结果条数限制。
        for (int offset = 0; offset < uniqueIds.size(); offset += 500) {
            Query fetchQuery = em.createQuery(plan.fetchStatement(idsParameter), plan.rootType);
            bindDerivedParameters(fetchQuery, parameterValues);
            fetchQuery.setParameter(idsParameter, uniqueIds.subList(offset, Math.min(offset + 500, uniqueIds.size())));
            for (Object entity : fetchQuery.getResultList()) {
                entities.put(em.getEntityManagerFactory().getPersistenceUnitUtil().getIdentifier(entity), (T) entity);
            }
        }
        List<T> result = new ArrayList<>(ids.size());
        for (Object id : ids) {
            T entity = entities.get(id);
            if (entity != null) {
                result.add(entity);
            }
        }
        return result;
    }

    private boolean hasNamedParameter(Query query, String name) {
        return query.getParameters().stream().anyMatch(parameter -> name.equals(parameter.getName()));
    }

    private void bindDerivedParameters(Query derived, List sourceValues) {
        // 复用原参数绑定器，保留 ValueHolder、JSON 类型包装及原自动转换语义。
        List maps = (List) sourceValues.stream().filter(value -> value instanceof Map).collect(Collectors.toList());
        setParams(false, getParamStartIndex(false), derived, maps);
        int position = getParamStartIndex(false);
        for (Object value : sourceValues) {
            if (value instanceof Map) {
                continue;
            }
            final int currentPosition = position++;
            boolean present = derived.getParameters().stream().anyMatch(parameter ->
                    Objects.equals(parameter.getPosition(), currentPosition)
                            || Integer.toString(currentPosition).equals(parameter.getName()));
            if (present) {
                setParams(false, currentPosition, derived, Collections.singletonList(value));
            }
        }
    }

    @Override
    public Long countQueryResult(boolean isNative, String statement, Object... paramValues) {
        return withQueryEntityManager(!isNative && CollectionFetchQueryPlan.mayContainFetch(statement),
                em -> executeCountQueryResult(em, isNative, statement, paramValues));
    }

    private Long executeCountQueryResult(EntityManager em, boolean isNative, String statement, Object... paramValues) {

        List paramValueList = flattenParams(null, paramValues);

        if (!paramValueList.isEmpty()) {
            statement = replacePlaceholder(isNative, statement);
        }

        if (logger.isDebugEnabled()) {
            logger.debug("Count result JPQL:[" + statement + "]"
                    + ", native: " + isNative
                    + " , StartIndex: " + getParamStartIndex(isNative)
                    + " , Params:" + paramValueList.stream().map(this::toStrAndTrimMax).collect(Collectors.joining(",", "[", "]")));
        }


        Query query = isNative ? em.createNativeQuery(statement) : em.createQuery(statement);

        setParams(isNative, getParamStartIndex(isNative), query, paramValueList);

        if (!isNative && CollectionFetchQueryPlan.mayContainFetch(statement) && containsCollectionFetch(query)) {
            CollectionFetchQueryPlan plan = CollectionFetchQueryPlan.create(
                    CollectionFetchQueryParser.parse(statement), em.getMetamodel());
            Query countQuery = em.createQuery(plan.countStatement);
            bindDerivedParameters(countQuery, paramValueList);
            autoFlushAndClearBeforeQuery(em);
            return ((Number) countQuery.getSingleResult()).longValue();
        }

        autoFlushAndClearBeforeQuery(em);

        return query.unwrap(org.hibernate.query.SelectionQuery.class).getResultCount();
    }

    @Override
    public String getPKName(Object tableOrEntityClass) {

        if (tableOrEntityClass instanceof Class) {
            return getEntityIdAttrName(tableOrEntityClass);
        } else {
            //@todo 获取表的主键名称

        }

        return null;
    }

    @Override
    public String getParamPlaceholder(boolean isNative) {

//        return isNative ? MiniDao.DEFAULT_JDBC_PARAM_PLACEHOLDER : this.paramPlaceholder;

        return this.paramPlaceholder;
    }


    public int getParamStartIndex(boolean isNative) {

        //   return (isNative && paramStartIndex < 1) ? (paramStartIndex + 1) : paramStartIndex;

        boolean isJdbcParamPlaceholder = MiniDao.DEFAULT_JDBC_PARAM_PLACEHOLDER.trim().equals(this.getParamPlaceholder(isNative).trim());


        //如果是？占位符 并且不是原生查询才返回0

        return (isJdbcParamPlaceholder && !isNative) ? 0 : 1;

    }

    /**
     * 尝试使用代理的DAO类
     * <p/>
     * 解决
     *
     * @return
     */

    private transient JpaDao proxyDao = null;

    @Override
    public JpaDao getDao() {

        if (applicationContext != null && proxyDao == null) {
            proxyDao = applicationContext.getBean(JpaDao.class);
        }

        if (proxyDao != null) {
            return proxyDao;
        }

        return this;
    }


    private Class tryFindResultClass(Object... queryObjs) {

        Class resultClass = null;

        if (queryObjs == null
                || queryObjs.length == 0) {
            return resultClass;
        }

        List<Object> queryObjList = tryGetEntityClassAndClear(
                //展开嵌套参数，过滤简单的类型，
                filterQueryObjSimpleType(expandAndFilterNull(null, Arrays.asList(queryObjs)), null), null
        );

        for (Object queryObj : queryObjList) {

            if (queryObj == null) {
                continue;
            }

            if (queryObj instanceof ResultClassSupplier) {
                resultClass = ((ResultClassSupplier) queryObj).get();
                if (isValidClass(resultClass)) {
                    break;
                }
            }

            if (queryObj instanceof QueryOption) {
                resultClass = ((QueryOption) queryObj).getResultClass();
                if (isValidClass(resultClass)) {
                    break;
                }
            }

            TargetOption targetOption = AnnotatedElementUtils.findMergedAnnotation(queryObj.getClass(), TargetOption.class);

            //注解优先
            if (targetOption != null) {
                resultClass = targetOption.resultClass();
                if (isValidClass(resultClass)) {
                    break;
                }
            }

            ResultOption resultOption = AnnotatedElementUtils.findMergedAnnotation(queryObj.getClass(), ResultOption.class);

            //注解优先
            if (resultOption != null) {
                resultClass = resultOption.resultClass();
                if (isValidClass(resultClass)) {
                    break;
                }
            }

        }

        return resultClass;
    }

    /**
     * 获取枚举字段存储的类型
     *
     * @param field
     * @param enumType
     * @return
     */
    @Override
    public Class<?> getEnumConvertType(Field field, Class<?> enumType) {

        Enumerated e = field.getAnnotation(Enumerated.class);

        if (e == null || EnumType.ORDINAL.equals(e.value())) {
            return Integer.class;
        } else {
            return String.class;
        }

    }

    private boolean isValidClass(Class clazz) {
        return clazz != null && clazz != Void.class;
    }

    @Override
    public <T> SelectDao<T> forSelect(Object... queryObjs) {
        return forSelect(null, queryObjs);
    }

    public <T> SelectDao<T> forSelect(Class<?> resultType, Object... queryObjs) {

        if (resultType == null) {
            resultType = tryFindResultClass(queryObjs);
        }

        SelectDao selectDao = null;

        if (!hasType(resultType, queryObjs)
                && hasSelectStatementField(resultType)) {
            selectDao = newDao(SelectDao.class, queryObjs, resultType);
        } else {
            selectDao = newDao(SelectDao.class, queryObjs);
        }

        //设置默认的返回类型
        selectDao.setDefaultResultType(resultType);

        return selectDao;
    }

    @Override
    public long countByQueryObj(Object... queryObjs) {
        return forSelect(queryObjs).count();
    }


    @Override
    public <E> List<E> findByQueryObj(Object... queryObjs) {
        return findByQueryObj((Class<E>) null, queryObjs);
    }


    /**
     * 查询分页数据
     * <p>
     * 参考注解类PageOption {@link PageOption}
     * <p>
     * 参考 PagingData  {@link DefaultPagingData}
     *
     * @param pagingHolderInstanceOrClass 分页结果存放对象，分页对象必须使用 PageOption 进行注解
     * @param queryObjs                   查询对象
     * @return 返回分页对象
     * @since 2.5.1 新增方法
     */
    @Override
    public <P> P findPageByQueryObj(Class<?> resultType, Object pagingHolderInstanceOrClass, Object... queryObjs) {
        return PagingQueryHelper.findPageByQueryObj(this, resultType, pagingHolderInstanceOrClass, queryObjs);
    }

    @Override
    public <E> RS<E> findTotalsAndResultList(Object... queryObjs) {

        Class type = tryFindResultClass(queryObjs);

        SelectDao selectDao = forSelect(queryObjs);

        return new TRS<E>()
                .setTotals(selectDao.count())
                .setResultList((List<E>) selectDao.find(type));
    }


    @Override
    public <E> List<E> findByQueryObj(Class<E> resultType, Object... queryObjs) {

        if (resultType == null) {
            resultType = tryFindResultClass(queryObjs);
        }

        return forSelect(resultType, queryObjs).find(resultType);
    }


    @Override
    public <E> E findOneByQueryObj(boolean isExpectUnique, Class<E> resultType, Object... queryObjs) {

        if (resultType == null) {
            resultType = tryFindResultClass(queryObjs);
        }

        if (!hasType(resultType, queryObjs)
                && hasSelectStatementField(resultType)) {
            return (E) newDao(SelectDao.class, queryObjs, resultType).findOne(isExpectUnique, resultType);
        }

        return (E) newDao(SelectDao.class, queryObjs).findOne(isExpectUnique, resultType);
    }


    /**
     * 判断是否包含指定类型
     *
     * @param type
     * @param queryObjs
     * @return
     */
    private static boolean hasType(Class<?> type, Object... queryObjs) {

        if (type == null || queryObjs == null || queryObjs.length == 0) {
            return false;
        }

        return Stream.of(queryObjs)
                .filter(Objects::nonNull)
                .map(o -> o instanceof Class ? (Class<?>) o : o.getClass())
                .anyMatch(t -> t == type || type.isAssignableFrom(t));
    }

    /// /////////////////////////////////////////////////////////////////////////////////////////////////

    private Query setRange(Query query, int index, int count) {

        if (index > 0) {
            query.setFirstResult(index);
        }

        if (count > 0) {
            query.setMaxResults(count);
        }

        return query;
    }

    private int setParams(boolean isNative, int pIndex, Query query, List paramValueList) {

        Map<Object, Parameter> parameterMap = new LinkedHashMap<>();

        Set<Parameter<?>> parameters = query.getParameters();

        for (Parameter<?> p : parameters) {
            parameterMap.put(StringUtils.hasText(p.getName()) ? p.getName() : p.getPosition(), p);
        }

        for (Object paramValue : paramValueList) {

            //如果是Map,
            if (paramValue instanceof Map) {
                //如果是Map，就设置命名参数
                for (Map.Entry<Object, Parameter> entry : parameterMap.entrySet()) {
                    if (!(entry.getKey() instanceof String key)) continue;
                    Object value;
                    try {
                        value = unwrapValueHolder(ObjectUtil.getIndexValue(paramValue, key, true));
                    } catch (Exception missing) {
                        continue;
                    }
                    if (value instanceof JsonParam<?> json) {
                        setJsonParam(query, key, json);
                    } else {
                        try {
                            query.setParameter(key, tryAutoConvertParamValue(isNative, parameterMap, key, value));
                        } catch (Exception ignored) {
                            // 保留普通上下文参数的兼容行为。
                        }
                    }
                }
            } else {

                if (paramValue instanceof ValueHolder) {
                    paramValue = ((ValueHolder) paramValue).get();
                }

                if (paramValue instanceof JsonParam) {
                    setJsonParam(query, pIndex, (JsonParam<?>) paramValue);
                    pIndex++;
                    continue;
                }

                //参数解包, 用于兼容复杂的类型
                if (paramValue instanceof PrimitiveValueWrapper) {
                    paramValue = ((PrimitiveValueWrapper) paramValue).get();
                }

                paramValue = tryAutoConvertParamValue(isNative, parameterMap, pIndex, paramValue);

                //尝试使用命名参数
                if (parameterMap.containsKey("" + pIndex)) {
                    query.setParameter("" + pIndex, paramValue);
                } else {
                    query.setParameter(pIndex, paramValue);
                }

                //关键步骤
                pIndex++;
            }
        }

        return pIndex;
    }

    private Object unwrapValueHolder(Object paramValue) {
        return paramValue instanceof ValueHolder ? ((ValueHolder) paramValue).get() : paramValue;
    }

    private void setJsonParam(Query query, Object paramKey, JsonParam<?> jsonParam) {
        try {
            setParameterValue(query, paramKey, toJsonTypedParameterValue(query, jsonParam));
        } catch (RuntimeException original) {
            // Hibernate 将 JSON 类型的 String 视作已编码文档，不能降级为普通 VARCHAR。
            if (jsonParam.get() instanceof String) throw original;
            try {
                JsonParam<String> encoded = JsonParam.of(JSON.toJSONString(jsonParam.get()));
                setParameterValue(query, paramKey, toJsonTypedParameterValue(query, encoded));
            } catch (RuntimeException retry) {
                if (retry != original) original.addSuppressed(retry);
                throw original;
            }
        }
    }

    static Object toJsonTypedParameterValue(Query query, JsonParam<?> jsonParam) {
        org.hibernate.query.Query<?> hibernateQuery = query.unwrap(org.hibernate.query.Query.class);
        SessionFactoryImplementor sessionFactory = (SessionFactoryImplementor) hibernateQuery.getSession().getFactory();
        Object value = jsonParam.get();
        @SuppressWarnings({"unchecked", "rawtypes"})
        BasicType<Object> jsonType = (BasicType) sessionFactory.getTypeConfiguration()
                .getBasicTypeRegistry()
                .resolve(value != null ? value.getClass() : Object.class, SqlTypes.JSON);
        return new TypedParameterValue<>(jsonType, value);
    }

    private static void setParameterValue(Query query, Object paramKey, Object paramValue) {
        if (paramKey instanceof String) {
            query.setParameter((String) paramKey, paramValue);
        } else {
            query.setParameter(((Number) paramKey).intValue(), paramValue);
        }
    }

    private Object tryAutoConvertParamValue(boolean isNative, Map<Object, Parameter> parameterMap, Object paramKey, Object paramValue) {

        //自动转换数据类型
        //@todo 观察，需要关注性能问题
        //@todo 数据自动转换，关注 ConditionBuilderImpl.tryToConvertValue

        if (paramValue == null) {
            return paramValue;
        }

        Parameter parameter = parameterMap.get(paramKey);

        if (parameter == null && (paramKey instanceof Number)) {
            parameter = parameterMap.get(paramKey.toString());
        }

        try {
            Class<?> requireParameterType = parameter != null ? parameter.getParameterType() : null;

            if (requireParameterType != null
                    && !requireParameterType.isAssignableFrom(paramValue.getClass())) {

                paramValue = ObjectUtil.convert(paramValue, requireParameterType);
            }

        } catch (Exception e) {
            logger.warn(" try to convert param [" + paramKey + "] value error: " + ExceptionUtils.getRootCauseInfo(e));
        }

        return paramValue;
    }

    /**
     * 关键方法，把数组或是集合嵌套的参数，按顺序提取出来，抚平
     *
     * @param valueHolder
     * @param paramValues
     * @return
     */
    public List flattenParams(List valueHolder, Object... paramValues) {

        if (valueHolder == null) {
            valueHolder = new ArrayList(7);
        }

        if (paramValues == null) {
            return valueHolder;
        }

        //扁平化 Map
        final Map<String, Object> namedParams = new LinkedHashMap<>();

        for (Object paramValue : paramValues) {

            if (paramValue instanceof Iterable) {
                for (Object pv : ((Iterable) paramValue)) {
                    flattenParams(valueHolder, pv);
                }
            } else if (paramValue instanceof Iterator) {
                Iterator iterator = (Iterator) paramValue;
                while (iterator.hasNext()) {
                    flattenParams(valueHolder, iterator.next());
                }
            } else if (paramValue != null && paramValue.getClass().isArray()) {
                int length = Array.getLength(paramValue);
                for (int i = 0; i < length; i++) {
                    flattenParams(valueHolder, Array.get(paramValue, i));
                }
            } else if (paramValue instanceof Map) {
                //扁平化 Map，所有的都合并到同一个 Map
                namedParams.putAll(Map.class.cast(paramValue));
            } else {
                valueHolder.add(paramValue);
            }

        }

        if (namedParams.size() > 0) {
            valueHolder.add(namedParams);
        }

        return valueHolder;
    }

}
