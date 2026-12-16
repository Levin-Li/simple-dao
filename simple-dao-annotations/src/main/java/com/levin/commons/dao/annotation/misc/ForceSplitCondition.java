package com.levin.commons.dao.annotation.misc;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 强制将数组或 Iterable 查询参数逐项拆成独立条件。仅当默认处理会把多个候选值
 * 作为一个整体，而查询需要每个值分别匹配时使用。
 * <p>
 * 例如，实体的 roleList 是按 JSON 整体映射的集合。传入 ["admin", "editor"]
 * 时，以下写法分别检查两个角色，任意一个存在即可匹配：
 * <pre>{@code
 * @OR(autoClose = true)
 * @ForceSplitCondition
 * @Eq(value = "roleList", jsonPath = "$[*]")
 * List<String> roles;
 * }</pre>
 * 拆分优先于原子值标记和操作符自身的集合处理规则。条件之间的逻辑关系由
 * {@code @OR} 等逻辑注解决定。未指定分组时沿用所在条件组的逻辑。
 * <ul>
 *   <li>普通字符串属性上的 {@code @Contains} 默认会逐项处理列表，无需加此注解。</li>
 *   <li>需要一个完整参数组的 {@code @In}、{@code @NotIn}、{@code @Between} 通常应保留默认行为。</li>
 *   <li>不拆分逗号分隔的字符串，不改变实体映射和 {@code @Update} 的整体赋值。</li>
 * </ul>
 */
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Inherited
public @interface ForceSplitCondition {

    /**
     * 描述强制拆分的原因。
     *
     * @return 当前字段强制拆分条件的用途说明
     */
    String desc() default "强制拆解集合查询条件";
}
