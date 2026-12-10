package com.levin.commons.dao.codegen;

import jakarta.annotation.PostConstruct;
import jakarta.persistence.Column;
import jakarta.persistence.PrePersist;
import com.levin.commons.dao.codegen.model.FieldModel;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 验证生成期探针不改变实体真实持久化校验或泄漏临时值。 */
class DefaultEntityProbeTest {

    static class ValidatedEntity {
        @Column(nullable = false) String legalSubjectId;
        @Column(nullable = false) String providerCode;
        String status;
        boolean postConstructCalled;

        @PostConstruct public void initialize() { postConstructCalled = true; }
        @PrePersist public void beforePersist() {
            if (status == null) status = "未开始";
            if (legalSubjectId == null || providerCode == null) throw new IllegalStateException("必填字段缺失");
        }
    }

    static class RegularEntity {
        String status;
        @PrePersist public void beforePersist() { status = "原有默认值"; }
    }

    static class InvalidFields {
        @Column(nullable = false) final String locked = null;
        @Column(nullable = false) static String shared;
        @Column(nullable = false) Integer numeric;
        @Column String optional;
        @Column(nullable = false) String alreadySet = "已有值";
    }

    static class LeakyEntity {
        @Column(nullable = false) String required;
        String copied;
        @PrePersist public void beforePersist() { copied = required; }
    }

    static class OrdinaryMarkerEntity {
        String note = "__SIMPLE_DAO_CODEGEN_PROBE__";
    }

    private static String seed(String field) { return ValidatedEntity.class.getName() + "#" + field; }

    @Test
    void 未配置时保持原有生命周期与异常() {
        // 未显式配置时仍调用原回调，异常不能被吞掉。
        var entity = new ValidatedEntity();
        assertThrows(IllegalStateException.class, () -> DefaultEntityProbe.initialize(entity, null));
        assertTrue(entity.postConstructCalled);
        assertNull(entity.legalSubjectId);
        assertNull(entity.providerCode);
        var regular = new RegularEntity();
        assertDoesNotThrow(() -> DefaultEntityProbe.initialize(regular, null));
        assertEquals("原有默认值", regular.status);
    }

    @Test
    void 指定必填字段只在回调期间有临时值() {
        // 生命周期默认状态保留，探针字段恢复为空且真实回调仍拒绝缺失数据。
        var entity = new ValidatedEntity();
        String config = seed("legalSubjectId") + "," + seed("providerCode");
        DefaultEntityProbe.validateTargets(List.of(ValidatedEntity.class), config);
        DefaultEntityProbe.initialize(entity, config);
        assertTrue(entity.postConstructCalled);
        assertEquals("未开始", entity.status);
        assertNull(entity.legalSubjectId);
        assertNull(entity.providerCode);
        assertThrows(IllegalStateException.class, entity::beforePersist);
    }

    @Test
    void 实际字段模型保留状态默认值且不暴露探针() throws Exception {
        // 调用真实字段模型构建，确认临时必填值不会变为创建表单默认值。
        Field cache = ServiceModelCodeGenerator.class.getDeclaredField("srcFileCompilationMap");
        cache.setAccessible(true);
        Object previous = cache.get(null);
        cache.set(null, new HashMap<>());
        try {
            Method build = ServiceModelCodeGenerator.class.getDeclaredMethod("buildFieldModel",
                    Class.class, Map.class, boolean.class, String.class);
            build.setAccessible(true);
            String config = seed("legalSubjectId") + "," + seed("providerCode");
            @SuppressWarnings("unchecked")
            List<FieldModel> fields = (List<FieldModel>) build.invoke(null, ValidatedEntity.class,
                    Map.of(DefaultEntityProbe.CONFIG_KEY, config), false, "create");
            var status = fields.stream().filter(field -> "status".equals(field.getName())).findFirst().orElseThrow();
            assertTrue(status.isHasDefaultValue());
            assertTrue(status.getDefaultValue().contains("未开始"));
            for (String name : List.of("legalSubjectId", "providerCode")) {
                var field = fields.stream().filter(item -> name.equals(item.getName())).findFirst().orElseThrow();
                assertFalse(field.isHasDefaultValue(), name);
                assertFalse(field.getDefaultValue().contains("SIMPLE_DAO_CODEGEN_PROBE"), name);
            }
        } finally {
            cache.set(null, previous);
        }
    }

    @Test
    void 探针被回调复制到其他默认值时拒绝生成() throws Exception {
        // 通过真实字段模型验证传播检查，不能把探针写入创建请求元数据。
        Field cache = ServiceModelCodeGenerator.class.getDeclaredField("srcFileCompilationMap");
        cache.setAccessible(true);
        Object previous = cache.get(null);
        cache.set(null, new HashMap<>());
        try {
            Method build = ServiceModelCodeGenerator.class.getDeclaredMethod("buildFieldModel",
                    Class.class, Map.class, boolean.class, String.class);
            build.setAccessible(true);
            var failure = assertThrows(java.lang.reflect.InvocationTargetException.class,
                    () -> build.invoke(null, LeakyEntity.class,
                            Map.of(DefaultEntityProbe.CONFIG_KEY, LeakyEntity.class.getName() + "#required"), false, "create"));
            assertInstanceOf(IllegalStateException.class, failure.getCause());
            assertTrue(failure.getCause().getMessage().contains("探针传播"));
        } finally {
            cache.set(null, previous);
        }
    }

    @Test
    void 未使用探针的实体可保留同名普通默认值() throws Exception {
        // 泄漏保护只约束实际启用探针的实体，不改变原有默认值语义。
        Field cache = ServiceModelCodeGenerator.class.getDeclaredField("srcFileCompilationMap");
        cache.setAccessible(true);
        Object previous = cache.get(null);
        cache.set(null, new HashMap<>());
        try {
            Method build = ServiceModelCodeGenerator.class.getDeclaredMethod("buildFieldModel",
                    Class.class, Map.class, boolean.class, String.class);
            build.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<FieldModel> fields = (List<FieldModel>) build.invoke(null, OrdinaryMarkerEntity.class,
                    Map.of(), false, "create");
            var note = fields.stream().filter(field -> "note".equals(field.getName())).findFirst().orElseThrow();
            assertTrue(note.getDefaultValue().contains("SIMPLE_DAO_CODEGEN_PROBE"));
        } finally {
            cache.set(null, previous);
        }
    }

    @Test
    void 非预期异常仍拒绝且临时字段恢复() {
        // 只配置一个字段不能掩盖另一必填校验；异常后临时数据必须清理。
        var entity = new ValidatedEntity();
        assertThrows(IllegalStateException.class, () -> DefaultEntityProbe.initialize(entity, seed("legalSubjectId")));
        assertNull(entity.legalSubjectId);
        assertNull(entity.providerCode);
    }

    @Test
    void 无效字段重复配置及未知实体均拒绝() {
        // 拒绝非字符串、可空、final、已有值、重复和不存在的目标。
        for (String field : List.of("locked", "shared", "numeric", "optional", "alreadySet", "missing")) {
            var entity = new InvalidFields();
            String config = InvalidFields.class.getName() + "#" + field;
            assertThrows(IllegalArgumentException.class, () -> DefaultEntityProbe.initialize(entity, config), field);
        }
        assertThrows(IllegalArgumentException.class,
                () -> DefaultEntityProbe.initialize(new ValidatedEntity(), seed("legalSubjectId") + "," + seed("legalSubjectId")));
        assertThrows(IllegalArgumentException.class,
                () -> DefaultEntityProbe.validateTargets(List.of(RegularEntity.class), seed("legalSubjectId")));
        assertThrows(IllegalArgumentException.class,
                () -> DefaultEntityProbe.initialize(new ValidatedEntity(), "invalid-target"));
    }
}
