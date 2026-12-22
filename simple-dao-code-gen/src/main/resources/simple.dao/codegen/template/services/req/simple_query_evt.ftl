package ${packageName};

<#--import static ${modulePackageName}.ModuleOption.*;-->
import static ${modulePackageName}.entities.EntityConst.*;

import io.swagger.v3.oas.annotations.media.Schema;
import com.levin.commons.dao.annotation.Ignore;

import com.levin.commons.dao.*;
import com.levin.commons.dao.annotation.*;
import com.levin.commons.dao.annotation.update.*;
import com.levin.commons.dao.annotation.select.*;
import com.levin.commons.dao.annotation.stat.*;
import com.levin.commons.dao.annotation.order.*;
import com.levin.commons.dao.annotation.logic.*;
import com.levin.commons.dao.annotation.misc.*;

import com.levin.commons.service.domain.*;
import com.levin.commons.dao.support.*;
import com.levin.commons.service.support.*;

import org.springframework.format.annotation.*;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import jakarta.validation.constraints.*;
import jakarta.annotation.*;

import lombok.*;
import lombok.experimental.*;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import ${servicePackageName}.info.*;
import ${entityClassName};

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
 * 查询${entityTitle}
 * <p>
 * 这个一个生成的代码,  请务必不要修改这个类文件, 否则会导致后续无法再生成代码.
 *
 * @author Auto gen by simple-dao-codegen, @time: ${.now}, 代码生成哈希校验码：[]，请不要修改和删除此行内容。
 *
 */
@Schema(title = QUERY_ACTION + BIZ_NAME)
@Data
//${(fields?size > 0) ? string('','//')}@AllArgsConstructor
@NoArgsConstructor
//@Builder
//@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Accessors(chain = true)
@FieldNameConstants
<#list classModel.rbacInheritedAnnotations(false) as groupAnnotation>
${groupAnnotation}
</#list>
@TargetOption(entityClass = ${entityName}.class, alias = E_${entityName}.ALIAS, resultClass = ${entityName}Info.class)
public class ${className}<T extends ${className}<T>> extends ${reqExtendClass}<#if requestImplementsListStr?has_content> implements ${requestImplementsListStr}</#if> {

    private static final long serialVersionUID = ${serialVersionUID}L;


<#if publicPersonal!false>
    // 未绑定时保留原始个人边界。绑定后按本人或无拥有者查询，禁止从 HTTP 绑定读取者。
    @JsonIgnore
    @Setter(AccessLevel.NONE)
    @OR(autoClose = true, condition = "hasPersonalReader()")
    @Eq(value = "ownerId", condition = "hasPersonalReader()")
    @IsNull(value = "ownerId", condition = "hasPersonalReader() && !personalOnly")
    @SimpleOrderBy(order = Integer.MIN_VALUE, condition = "hasPersonalReader()",
            expr = "'case when " + E_${entityName}.ALIAS + ".ownerId is not null then 0 when "
                    + E_${entityName}.ALIAS + ".orgId is not null then 1 when "
                    + E_${entityName}.ALIAS + ".tenantId is not null then 2 else 3 end asc'")
    private String personalReader;

    @Ignore
    @Schema(title = "仅查询本人私有记录")
    private boolean personalOnly;

    public boolean hasPersonalReader() {
        return personalReader != null;
    }

    /** 可信入口绑定当前身份。使用精确组织，不能让授权组织列表扩大公有范围。 */
    public void bindPersonalReader(String tenant, String org, String user) {
        if (user == null || user.isBlank() || tenant != null && tenant.isBlank()
                || org != null && (org.isBlank() || tenant == null))
            throw new IllegalArgumentException("无效的读取上下文");
        setTenantId(tenant);
        setOrgId(org);
        setOrgIdList(org == null ? List.of() : List.of(org));
        setOwnerId(user);
        setOwnerIdList(List.of(user));
        personalReader = user;
        isContainsPublicData = true;
        isContainsOrgPublicData = true;
        enableDefaultOrderBy = false;
    }

    @Override public boolean ownerIdListCondition(boolean query, boolean delete) {
        return !(query && hasPersonalReader()) && super.ownerIdListCondition(query, delete);
    }

    @Override public boolean ownerIdCondition(boolean query, boolean delete) {
        return !(query && hasPersonalReader()) && super.ownerIdCondition(query, delete);
    }

    @Override public boolean tenantIsNullCondition(boolean query) {
        if (query && hasPersonalReader() && tenantId == null) return true;
        return super.tenantIsNullCondition(query);
    }

    @Override public boolean orgDataCondition(boolean query, boolean publicData) {
        if (query && hasPersonalReader()) return publicData;
        return super.orgDataCondition(query, publicData);
    }

    @Override protected void checkOrgScopeParam() {
        if (!hasPersonalReader() || orgId != null) super.checkOrgScopeParam();
    }

</#if>
<#if classModel.isType('com.levin.commons.dao.domain.MultiTenantPublicObject')>
    @Schema(title = "是否包含平台公共数据")
    @Ignore
    boolean isContainsPublicData = true;

</#if>
<#if classModel.isType('com.levin.commons.dao.domain.OrganizedPublicObject')>
    @Schema(title = "是否包含组织公共数据")
    @Ignore
    boolean isContainsOrgPublicData = true;

</#if>
<#if classModel.isType('com.levin.commons.dao.domain.ConfidentialObject')>
    @Schema(title = "是否是机密数据")
    @Ignore
    @JsonIgnore
    final boolean isConfidentialObject = true;

</#if>
    @Ignore
    @Schema(title = "排序字段")
    String orderBy;

    //@Ignore
    @Schema(title = "排序方向")
    @SimpleOrderBy(expr = "'" + E_${entityName}.ALIAS + ".' + orderBy + ' ' + (orderDir?:'')", condition = "#isNotEmpty(orderBy)", remark = "生成带实体别名的排序表达式")
<#if classModel.isType('com.levin.commons.dao.domain.SortableObject')>
    @OrderBy(value = E_${entityName}.orderCode, condition = "#enableDefaultOrderBy && (#isEmpty(orderBy))", order = Integer.MAX_VALUE - 10000, scope = OrderBy.Scope.OnlyForNotGroupBy, desc = "默认按顺序排序")
</#if>
<#if classModel.findFirstAttr('createTime','addTime','occurTime')??>
    @OrderBy(value = E_${entityName}.${classModel.findFirstAttr('createTime','addTime','occurTime')}, condition = "#enableDefaultOrderBy && (#isEmpty(orderBy))", order = Integer.MAX_VALUE - 10000, scope = OrderBy.Scope.OnlyForNotGroupBy, desc = "默认按时间排序")
</#if>
    OrderBy.Type orderDir = OrderBy.Type.Desc;

    @Schema(title = "查询的字段列表", description = "逗号隔开，默认查询所有的字段")
    @Select(value = C.FIELD_VALUE, alias = C.BLANK_VALUE, condition = "#_isQuery && #isNotEmpty(#_fieldVal)")
    Set<String> selectColumns;

    public T setOrderBy(String orderBy) {
        //要防止SQL注
        return checkSQLInject(this.orderBy = orderBy);
    }

    public T setSelectColumns(Set<String> selectColumns) {
        //要防止SQL注
        return checkSQLInject(this.selectColumns = selectColumns);
    }

    public T selectColumns(String... selectColumns) {
        return setSelectColumns(Stream.of(selectColumns).filter(Objects::nonNull).collect(Collectors.toSet()));
    }

    public T setOrderDir(OrderBy.Type orderDir) {
        this.orderDir = orderDir;
        return (T) this;
    }

    <#-- 查询前的动作 -->
    @PostConstruct
    public void preQuery() {
        //@todo 查询之前初始化数据
    }
}
