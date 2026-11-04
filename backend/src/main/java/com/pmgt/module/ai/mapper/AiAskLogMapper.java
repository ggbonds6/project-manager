package com.pmgt.module.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pmgt.module.ai.dto.AiConversationVO;
import com.pmgt.module.ai.entity.AiAskLog;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface AiAskLogMapper extends BaseMapper<AiAskLog> {

    /**
     * 会话列表（V20）：当前用户自己的会话按最近活跃倒序，一行 = 一个会话。
     *
     * <p>为什么用窗口函数一把查而不是「先 group by 再逐会话补首问」：
     * 首问（会话标题）需要"组内最早一行"的 question，group by 拿不到；
     * ROW_NUMBER 只取每组第一行，一次往返、无 N+1。崖山 Oracle 模式完整支持分析函数。
     *
     * <p>列名刻意 snake_case（map-underscore-to-camel-case 全局开启，实体字段是驼峰）；
     * {@code rn} 不在 VO 里，MyBatis 会忽略多出的列。
     */
    @Select("SELECT * FROM ( "
            + " SELECT t.conversation_id AS conversation_id, "
            + "        COUNT(*)      OVER (PARTITION BY t.conversation_id) AS turns, "
            + "        MAX(t.create_time) OVER (PARTITION BY t.conversation_id) AS last_time, "
            + "        ROW_NUMBER()  OVER (PARTITION BY t.conversation_id "
            + "                            ORDER BY t.create_time ASC, t.id ASC) AS rn, "
            + "        t.question    AS question, "
            + "        t.project_id  AS project_id "
            + "   FROM ai_ask_log t "
            + "  WHERE t.user_id = #{userId} AND t.conversation_id IS NOT NULL "
            + ") WHERE rn = 1 "
            + " ORDER BY last_time DESC, conversation_id ASC")
    List<AiConversationVO> selectConversations(@Param("userId") Long userId);
}
