package com.levin.commons.dao.codegen;

import com.levin.commons.dao.domain.*;
import jakarta.persistence.Column;
import org.springframework.util.ReflectionUtils;
import java.util.*;

/** 只有可信构建清单中的实体才改变个人数据行为。 */
final class PublicPersonalEntities {
    static final String KEY = "publicPersonalEntities";
    private PublicPersonalEntities() {}

    private static Set<String> names(Object value) {
        if (value == null || value.toString().isBlank()) return Set.of();
        return Set.of(value.toString().trim().split("\\s*,\\s*", -1));
    }

    static boolean enabled(Class<?> type, Object value) {
        return names(value).contains(type.getName());
    }

    static void validate(List<Class<?>> entities, Object value) {
        for (String name : names(value)) {
            var type = entities.stream().filter(t -> t.getName().equals(name)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("找不到公私有实体 " + name));
            var owner = ReflectionUtils.findField(type, "ownerId");
            Column column = owner == null ? null : owner.getAnnotation(Column.class);
            if (!PersonalObject.class.isAssignableFrom(type) || !OrganizedPublicObject.class.isAssignableFrom(type)
                    || !MultiTenantPublicObject.class.isAssignableFrom(type)
                    || OrganizedSharedObject.class.isAssignableFrom(type) || MultiTenantSharedObject.class.isAssignableFrom(type)
                    || owner == null || owner.getType() != String.class || column != null && (!column.nullable() || !column.insertable()))
                throw new IllegalArgumentException(name + " 必须实现个人和双层公共接口，使用可空可写的 String ownerId，不得混用共享接口");
        }
    }
}
