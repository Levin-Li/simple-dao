package com.levin.commons.dao.support;

import com.levin.commons.dao.PageOption;
import com.levin.commons.dao.PagingData;
import com.levin.commons.dao.annotation.Ignore;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.experimental.Accessors;
import lombok.experimental.FieldNameConstants;

import java.beans.Transient;
import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * 分页数据持有
 */

@Data
@Accessors(chain = true)
//@Builder
@FieldNameConstants
public class DefaultPagingData<T> implements PagingData<T>, Serializable {

    @Ignore
    @Schema(description = "总记录数")
    @PageOption(value = PageOption.Type.RequireTotals, remark = "查询结果会自动注入这个字段")
    Long totals = -1L;

    @Ignore
    @Schema(description = "页面编号")
    @PageOption(value = PageOption.Type.PageIndex, remark = "通过注解设置分页索引")
    Integer pageIndex = -1;

    @Ignore
    @Schema(description = "分页大小")
    @PageOption(value = PageOption.Type.PageSize, remark = "通过注解设置分页大小")
    Integer pageSize = -1;

    @Ignore
    @Schema(description = "数据集")
    @PageOption(value = PageOption.Type.RequireResultList, remark = "查询结果会自动注入这个字段")
    List<T> items;

    @Ignore
    @Schema(description = "扩展数据")
    Map<String, Object> extra;

    @Ignore
    @Schema(description = "分页Token")
    String pageToken;

//    @Ignore
//    @Schema(description = "是否有更多")
//    boolean hasMore;

    /**
     * java bean 规范，boolean 变量 用 is 做为前缀
     *
     * @return
     */
    public boolean isHasMore() {
        if (items == null || items.isEmpty() || pageSize == null || pageSize <= 0) {
            return false;
        }
        if (totals != null && totals >= 0 && pageIndex != null && pageIndex >= 1) {
            return (long) pageIndex * pageSize < totals;
        }
        return items.size() >= pageSize;
    }

    @Override
    public boolean hasMore() {
        return isHasMore();
    }

    @Transient
    @Override
    public T getFirst() {
        return isEmpty() ? null : items.get(0);
    }

    @Transient
    @Override
    public boolean isEmpty() {
        return items == null || items.isEmpty();
    }

    public DefaultPagingData() {
    }

    public DefaultPagingData(List<T> items) {
        this.items = items;
    }

    public DefaultPagingData(PagingData<T> pagingData) {
        this.items = pagingData.getItems();
        this.pageIndex = pagingData.getPageIndex();
        this.pageSize = pagingData.getPageSize();
        this.totals = pagingData.getTotals();
        this.pageToken = pagingData.getPageToken();
    }

}
