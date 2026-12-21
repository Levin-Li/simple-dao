package ${packageName};

//import static ${modulePackageName}.ModuleOption.*;
import static ${modulePackageName}.entities.EntityConst.*;

import io.swagger.v3.oas.annotations.media.Schema;
import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;
/////////////////////////////////////////////////////
import jakarta.validation.constraints.*;
import jakarta.annotation.*;
import lombok.*;
import lombok.experimental.*;
import java.util.*;

///////////////////////////////////////////////////////
import com.levin.commons.service.domain.*;
import com.levin.commons.service.support.*;
import com.levin.commons.dao.*;
import com.levin.commons.dao.annotation.*;
import com.levin.commons.dao.annotation.update.*;
import com.levin.commons.dao.annotation.select.*;
import com.levin.commons.dao.annotation.stat.*;
import com.levin.commons.dao.annotation.order.*;
import com.levin.commons.dao.annotation.logic.*;
import com.levin.commons.dao.annotation.misc.*;

import ${entityClassPackage}.*;
import static ${entityClassPackage}.E_${entityName}.*;
import ${modulePackageName}.services.commons.req.*;
////////////////////////////////////
//自动导入列表
<#list importList as imp>
import ${imp};
</#list>
////////////////////////////////////

/**
 * 新增${entityTitle}
 * <p>
 * 这个一个生成的代码,  请务必不要修改这个类文件, 否则会导致后续无法再生成代码.
 *
 * @author Auto gen by simple-dao-codegen, @time: ${.now}, 代码生成哈希校验码：[]，请不要修改和删除此行内容。
 *
 */
@Schema(title = CREATE_ACTION + BIZ_NAME)
@Data
@Accessors(chain = true)
@ToString(callSuper = true)
//@EqualsAndHashCode(callSuper = true)
@FieldNameConstants
//${(fields?size > 0) ? string('','//')}@AllArgsConstructor
@NoArgsConstructor
//@Builder
<#list classModel.rbacInheritedAnnotations(false) as groupAnnotation>
${groupAnnotation}
</#list>
@TargetOption(entityClass = ${entityName}.class, alias = E_${entityName}.ALIAS)
public class ${className} extends ${reqExtendClass}<#if requestImplementsListStr?has_content> implements ${requestImplementsListStr}</#if> {

    private static final long serialVersionUID = ${serialVersionUID}L;

<#if publicPersonal!false>
    @Schema(title = "是否私有", description = "默认私有。公有时由服务端校验当前范围的维护权限")
    @Ignore
    private Boolean privateOwned = true;

    @Ignore
    @com.fasterxml.jackson.annotation.JsonIgnore
    @Setter(AccessLevel.NONE)
    @Getter(AccessLevel.NONE)
    private transient List<String> authorizedPublicScope;

    /** 只允许由已鉴权的服务端调用，不能绑定请求中的身份或权限标志。 */
    public void bindOwnership(String tenant, String org, String user, boolean mayPublish) {
        if (user == null || user.isBlank() || tenant != null && tenant.isBlank()
                || org != null && (org.isBlank() || tenant == null))
            throw new IllegalArgumentException("无效的归属上下文");
        boolean publish = Boolean.FALSE.equals(privateOwned);
        if (publish && !mayPublish) throw new IllegalArgumentException("无权在当前范围创建公有记录");
        setTenantId(tenant);
        setOrgId(org);
        setOwnerId(publish ? null : user);
        authorizedPublicScope = publish ? Arrays.asList(tenant, org) : null;
    }

    public void verifyOwnership() {
        if (Boolean.FALSE.equals(privateOwned)) {
            if (!Arrays.asList(getTenantId(), getOrgId()).equals(authorizedPublicScope) || getOwnerId() != null)
                throw new IllegalArgumentException("公有记录必须通过服务端授权");
        } else if (getOwnerId() == null || getOwnerId().isBlank()
                || isUnsafeContext() && !getOwnerId().equals(get_currentUserId())) {
            throw new IllegalArgumentException("私有记录必须属于本人");
        }
    }

</#if>
<#list fields as field>
<#--    <#if (field.baseType && !field.pk && (!field.lazy || field.baseType) && !field.autoGenValue)>-->
    <#if (!field.notCreate && !field.autoGenValue && !field.jpaEntity && !field.hasJpaJoinColumn())>
<#--    @Schema(title = ${field.schemaTitle}<#if field.desc != ''> , description = ${field.schemaDesc}</#if> ${field.baseEntityField?string(', hidden = true', '')} ${(field.required && !field.baseEntityField)?string(', required = true, requiredMode = REQUIRED', '')})-->
    @Schema(title = ${field.schemaTitle}<#if field.defaultValue != ''> , defaultValue = "${field.defaultValue!}"</#if><#if field.desc != ''> , description = ${field.schemaDesc}</#if>${(field.baseEntityField && field.notUpdate)?string(' , hidden = true', '')})
    <#list field.annotations as annotation>
    <#--  默认创建请求不处理 -->
    ${(false)?string('//', '')}${annotation}
    </#list>
    <#list classModel.rbacAnnotations(field.name) as groupAnnotation>
    ${groupAnnotation}
    </#list>
    ${(field.modifiersPrefix!?trim!?length > 0)?string(field.modifiersPrefix, '')}${field.typeName} ${field.name}; //参考默认值<#if field.hasDefaultValue> =${(field.defaultValue!'')?trim?has_content?then(' '+(field.defaultValue!'')?trim, '')}</#if>

    </#if>
</#list>

    @PostConstruct
    public void prePersist() {
       //@todo 保存之前初始化数据，比如时间，初始状态等
<#list fields as field>
    <#if field.hasDefaultValue && false >

        ${field.primitive?string('//', '')} if(this.get${field.name?cap_first}() == null){
            this.set${field.name?cap_first}(${field.defaultValue!});
        ${field.primitive?string('//', '')} }
    </#if>
</#list>

<#if classModel.isType('com.levin.commons.dao.domain.ConfidentialObject') && hasConfidentialLevelField>
        if (confidentialLevel != null
              && get_confidentialDataAccessLevel() != null
              && confidentialLevel > get_confidentialDataAccessLevel()) {
               throw new IllegalArgumentException("confidentialLevel great than operator's dataAccessLevel " + get_confidentialDataAccessLevel());
        }
</#if>
    }
}
