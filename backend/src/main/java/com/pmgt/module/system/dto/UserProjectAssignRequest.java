package com.pmgt.module.system.dto;

import lombok.Data;

import java.util.List;

/**
 * 管理端「给用户分配项目」请求体：全量覆盖式（以后端保存的列表为准）。
 */
@Data
public class UserProjectAssignRequest {

    /** 分配给该用户的项目 id 全集（传空数组 = 清空分配，用户将看不到任何项目） */
    private List<Long> projectIds;
}
