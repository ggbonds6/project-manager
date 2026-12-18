package com.pmgt.module.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Agent 挂起轮次（V24）：模型"需要更多信息"时的一次快照。
 *
 * <p>为什么要落库而不是留在内存：反问意味着**这一轮没有结束**，用户可能几分钟后才回答，
 * 期间进程可能重启、请求可能落到另一台副本（本系统两台主系统共用库）。
 * 只有把快照持久化，{@code resume} 才能在任何实例上继续。
 *
 * <p>与 {@code ai_ask_log} 的分工：那边是**审计留痕**（只追加），这边是**可更新状态**
 * （NEED_INPUT → ANSWERED）。混在一起会让"历史记录"和"待办状态"互相污染。
 */
@Data
@TableName("ai_agent_turn")
public class AiAgentTurn implements Serializable {

    /** 等待用户澄清；超时未答自动失效 */
    public static final String NEED_INPUT = "NEED_INPUT";
    /** 已恢复并给出答案 */
    public static final String ANSWERED = "ANSWERED";
    public static final String FAILED = "FAILED";
    public static final String EXPIRED = "EXPIRED";

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 轮次标识（对外暴露；与 run-xxx 同风格，前端 resume 时回传） */
    private String turnId;
    private String conversationId;
    /** qa / pm / audit —— 与 Agent 注册表的 key 对齐 */
    private String agentKey;
    private String status;
    private Long projectId;
    private Long userId;
    /** 送往模型的消息快照（JSON 数组）：恢复时原样带上，避免"重来一遍"丢上下文 */
    private String messagesJson;
    /** 澄清内容（question/options/已收集槽位），恢复后据此补齐 */
    private String pendingJson;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private LocalDateTime expireAt;
}
