package com.levin.commons.dao.domain;

import com.alibaba.fastjson2.JSON;
import org.springframework.core.convert.TypeDescriptor;
import org.springframework.core.convert.converter.GenericConverter;

import java.util.List;
import java.util.Set;

/** 数据库存储 JSON 数字数组，更新时整个列表只绑定一个文本参数。 */
public final class TaskActionsConverter implements GenericConverter {
    @Override
    public Set<ConvertiblePair> getConvertibleTypes() {
        return Set.of(new ConvertiblePair(List.class, String.class),
                new ConvertiblePair(String.class, List.class));
    }

    @Override
    public Object convert(Object source, TypeDescriptor sourceType, TypeDescriptor targetType) {
        if (source == null || targetType.getType().isInstance(source)) {
            return source;
        }
        if (targetType.getType() == String.class) {
            return JSON.toJSONString(source);
        }
        String text = ((String) source).trim();
        // 旧示例由默认属性复制写入逗号分隔的数字，读取时兼容，后续写入统一使用 JSON。
        return JSON.parseArray(text.startsWith("[") ? text : "[" + text + "]", Integer.class);
    }
}
