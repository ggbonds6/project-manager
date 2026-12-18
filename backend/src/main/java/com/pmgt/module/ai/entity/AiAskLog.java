package com.pmgt.module.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * AI 问答留痕（V13）。
 *
 * <p>为什么每次问答都要落一行（不是「可选日志」）：
 * <ul>
 *   <li>AI 问答会触及「不该看的项目文档」这类风险，出了问题必须能倒查
 *       <b>谁、何时、问什么、当时被允许的范围是什么</b>——范围（{@code docIds}）尤其关键，
 *       因为它是主系统解析出来的，事后无法复算（附件可能已被删/重新解析）；</li>
 *   <li>「答不出来」的责任划分需要耗时与降级标记：是 AI 服务慢，还是向量检索降级成了关键词，
 *       日志里必须能看出来。</li>
 * </ul>
 *
 * <p>不继承 {@code BaseEntity}：留痕只追加、不更新也不逻辑删除（审计数据不允许被改），
 * 只需要一个提问时间。
 */
@Data
@TableName("ai_ask_log")
public class AiAskLog implements Serializable {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;
    private String userName;
    /** 用户原始问题。 */
    private String question;
    /** 作用域：项目 id（未限定时为空）。 */
    private Long projectId;
    /** 作用域：用户指定的附件 id（英文逗号分隔，列宽 1000，超长时按逗号边界截断）。 */
    private String attachmentIds;
    /** 实际发给 AI 服务的 doc_id（英文逗号分隔，列宽 2000，超长时按逗号边界截断）。 */
    private String docIds;
    /**
     * 作用域附件 id 完整值（V26，CLOB）：审计事实源。
     * attachment_ids 列只是前 1000 字符预览；本列未截断。存量行为 null。
     */
    private String attachmentIdsFull;
    /**
     * 实际发给 AI 的 doc_id 完整值（V26，CLOB）：**审计事实源**。
     * doc_ids 列只是前 2000 字符预览；本列未截断。存量行为 null。
     */
    private String docIdsFull;
    /** 引用条数。 */
    private Integer citedCount;
    private Long elapsedMs;
    /** 是否降级（向量检索不可用等）：1 是 / 0 否。 */
    private Integer degraded;
    /** 降级/异常提示原文。 */
    private String notice;
    /** 答案摘要（前 200 字），仅供日志快速浏览。 */
    private String answerDigest;

    /**
     * 完整答案原文（V17）：问答历史回看用。
     *
     * <p>V17 之前的存量行为 {@code null}——前端按「无全文，仅摘要」兜底显示。
     * 与 {@code answerDigest} 并存：摘要给列表快速浏览，全文给点开回看。
     */
    private String answer;

    /**
     * 本次问答调用主系统受控查询（{@code /api/ai/query/*}）的次数（V14）。
     *
     * <p>不是从 AI 服务自报的 toolTrace 里数的，而是主系统自己的计数
     * （见 {@code AiQueryUsageTracker}）：审计数据不能依赖被审计方自报，
     * 且 toolTrace 是给前端看的展示数据、字段随时可能变。
     *
     * <p>0 表示这次问答没有用系统数据（P0/P1 的存量行为）。
     */
    private Integer bizQueryCount;

    /**
     * 本次问答查过的 entity 去重清单（英文逗号分隔，V14）。
     *
     * <p>未发生受控查询时为 {@code null}（而不是空串）：日志查询里
     * 「没用过系统数据」与「用了但没记下 entity」必须能分开。
     */
    private String bizEntities;

    /**
     * 会话 id（V20）：同一会话的多轮问答共用一个 id，history 由后端按它从库里组装
     * （无状态化：AI 侧不持有会话状态，任何 main 实例都能组装出相同的 history）。
     *
     * <p>存量行为 {@code null}（V20 之前的问答不属于任何会话）；
     * 「删除会话」= 把该组记录的 conversation_id 置 NULL（审计留痕不删，只撤会话归属）。
     */
    private String conversationId;

    /**
     * 结构化明细快照（V21）：引用 / 工具轨迹 / 系统数据 整存一列 JSON。
     *
     * <p>为什么要有它：V17 只存了答案全文，而「引用了哪几页、模型查了什么、回传了哪些系统数据」
     * 只存在于当次响应里，页面刷新即丢——历史回看因此"和实际问答对不上、出处点不开"。
     *
     * <p>为什么是一列而不是三列或子表：留痕只追加、只整存整取、从不按引用反查；
     * 子表会引入外键/级联，与"审计数据不改不删"冲突。存量行 {@code null} 表示
     * 「这一轮没有留存明细」，前端据此如实提示，<b>不要</b>伪造成空数组。
     */
    private String answerPayload;

    /** 提问时间。 */
    private LocalDateTime createTime;
}
