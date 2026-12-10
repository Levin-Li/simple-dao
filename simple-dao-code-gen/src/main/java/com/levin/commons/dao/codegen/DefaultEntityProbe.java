package com.levin.commons.dao.codegen;

import com.levin.commons.utils.ClassUtils;
import jakarta.annotation.PostConstruct;
import jakarta.persistence.Column;
import jakarta.persistence.PrePersist;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 仅在代码生成期间为明确指定的必填字符串提供临时探针。 */
final class DefaultEntityProbe {
    static final String CONFIG_KEY = "defaultValueProbeFields";
    private static final String PROBE_VALUE = "__SIMPLE_DAO_CODEGEN_PROBE__";
    private static final String TARGET_PATTERN = "[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*#[A-Za-z_$][A-Za-z0-9_$]*";

    private DefaultEntityProbe() { }

    static void validateTargets(List<Class<?>> entities, Object rawConfig) {
        // 所有目标必须来自本次扫描的实体，避免拼写错误被静默忽略。
        Map<String, Set<String>> targets = parse(rawConfig);
        Map<String, Class<?>> known = new LinkedHashMap<>();
        entities.forEach(entity -> known.put(entity.getName(), entity));
        targets.forEach((name, fields) -> {
            Class<?> entity = known.get(name);
            if (entity == null) throw new IllegalArgumentException("生成期探针实体不存在: " + name);
            fields.forEach(field -> requireSeedField(entity, field));
        });
    }

    static boolean initialize(Object entity, Object rawConfig) {
        // 先检查配置与字段元数据，避免无效配置触发生命周期回调。
        if (entity == null) throw new IllegalArgumentException("生成期实体不可为空");
        Map<String, Set<String>> targets = parse(rawConfig);
        List<Field> fields = new ArrayList<>();
        for (String name : targets.getOrDefault(entity.getClass().getName(), Set.of())) {
            fields.add(requireSeedField(entity.getClass(), name));
        }

        // 保持原有 PostConstruct 顺序；任一初始化异常均不得吞掉。
        ClassUtils.invokeMethodByAnnotationTag(entity, true, PostConstruct.class);
        for (Field field : fields) {
            if (ReflectionUtils.getField(field, entity) != null) {
                throw new IllegalArgumentException("生成期探针字段已有值: " + field.getName());
            }
        }

        // 临时填充仅用于通过必填校验，读取默认值前无论成功或失败都要恢复。
        try {
            fields.forEach(field -> ReflectionUtils.setField(field, entity, PROBE_VALUE));
            ClassUtils.invokeMethodByAnnotationTag(entity, true, PrePersist.class);
        } finally {
            fields.forEach(field -> ReflectionUtils.setField(field, entity, null));
        }
        return !fields.isEmpty();
    }

    private static Map<String, Set<String>> parse(Object rawConfig) {
        // 配置仅接受精确实体与字段，不支持通配符或可执行表达式。
        Map<String, Set<String>> targets = new LinkedHashMap<>();
        if (rawConfig == null) return targets;
        if (!(rawConfig instanceof String)) throw new IllegalArgumentException("生成期探针配置必须是字符串");
        String config = ((String) rawConfig).trim();
        if (config.isEmpty()) return targets;
        for (String item : config.split(",", -1)) {
            String target = item.trim();
            if (!target.matches(TARGET_PATTERN)) throw new IllegalArgumentException("生成期探针配置格式无效");
            int separator = target.indexOf('#');
            String entity = target.substring(0, separator);
            String field = target.substring(separator + 1);
            if (!targets.computeIfAbsent(entity, ignored -> new LinkedHashSet<>()).add(field)) {
                throw new IllegalArgumentException("生成期探针配置重复: " + target);
            }
        }
        return targets;
    }

    private static Field requireSeedField(Class<?> entity, String name) {
        // 只允许原本必填的可写字符串，避免改变其他字段的默认值。
        Field field = ReflectionUtils.findField(entity, name);
        Column column = field == null ? null : field.getAnnotation(Column.class);
        if (field == null || field.getType() != String.class || Modifier.isStatic(field.getModifiers())
                || Modifier.isFinal(field.getModifiers()) || column == null || column.nullable()) {
            throw new IllegalArgumentException("生成期探针字段必须是可写的必填字符串: " + name);
        }
        ReflectionUtils.makeAccessible(field);
        return field;
    }

    static void rejectLeakedProbe(String value) {
        // 回调若把探针传播到其他默认值，拒绝输出而非泄漏虚构数据。
        if (value != null && value.contains(PROBE_VALUE)) {
            throw new IllegalStateException("生成期探针传播到其他默认值，拒绝生成");
        }
    }
}
