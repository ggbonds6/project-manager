package com.pmgt.ai.module.llm;

import com.pmgt.ai.common.config.AiSettings;
import com.pmgt.ai.module.retrieval.SearchScope;
import com.pmgt.ai.module.store.DocStore;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 问答编排：组装消息 → 跑工具调用循环 → 返回答案、引用与调用轨迹。
 *
 * <h2>与「文档抽取」({@link AnalyzeService}) 的分工</h2>
 *
 * <table border="1">
 *   <caption>抽取 vs 问答</caption>
 *   <tr><th></th><th>抽取</th><th>问答</th></tr>
 *   <tr><td>输入</td><td>一份文件 + 固定模板</td><td>一个问题 + 可选文档范围</td></tr>
 *   <tr><td>信息获取</td><td><b>全文直接给模型</b></td><td><b>模型自己检索</b>（工具调用）</td></tr>
 *   <tr><td>适合</td><td>"把这份合同的付款条款整理出来"</td><td>"这几份材料里，验收结论是什么？"</td></tr>
 * </table>
 *
 * <h2>上下文控制</h2>
 *
 * <ul>
 *   <li><b>历史只保留纯文本的问答对</b>（不带 tool_calls）——把工具调用中间过程塞回历史会让
 *       上下文迅速膨胀，且容易让模型"学样"重复调用；</li>
 *   <li>只保留最近 {@link #MAX_HISTORY_TURNS} 轮，更早的丢弃（长对话对文档问答的价值递减）。</li>
 * </ul>
 *
 * <h2>结构化引用</h2>
 *
 * <p>每次问答新建一份 {@link CitationRegistry} 并传进工具循环：模型看到的每条命中/整页原文都带
 * {@code cite} 编号，答案里的 {@code [1]} 与响应里的 {@code citations[0]} 是同一处出处，
 * 前端据此跳到附件第 {@code page_no} 页。注册表<b>只在这里创建</b>（工具与编排器都是单例，
 * 不能持有请求级状态）。
 *
 * <h2>P2 受控查询（{@code docs/AI前端与集成方案.md} §11）</h2>
 *
 * <p>主系统可以在 {@code /chat} 请求里带一份 {@link BizQuerySpec}（地址 + 短时效 scope_token）。
 * 它同样是<b>请求级对象、按参数传递</b>：有它才把 {@code query_business_data} 注册给模型、
 * 才往 system 提示词里追加业务路由规则；没有它，本类的行为与本版本前完全一致。
 */
@Service
public class QaService {

    /** 保留的历史问答轮数。 */
    public static final int MAX_HISTORY_TURNS = 6;

    private static final String NO_DOC_ANSWER =
            "> ⚠️ **还没有可问答的文档。**\n>\n"
                    + "> 请先在左侧上传文件（PDF / 图片），上传后我就能基于文件内容回答。";

    private final AiSettings settings;
    private final DocStore docStore;
    /** 文档库统一入口（无状态化 A 项，可为 null = 测试里的旧装配）：清单读它（OS 驱动 + 本地回退）。 */
    private final com.pmgt.ai.module.store.DocRepository docRepository;
    private final ToolAgent agent;

    /** 生产装配：文档清单走 {@link com.pmgt.ai.module.store.DocRepository}（M2，OS 驱动）。 */
    @org.springframework.beans.factory.annotation.Autowired
    public QaService(AiSettings settings, DocStore docStore, ToolAgent agent,
                     com.pmgt.ai.module.store.DocRepository docRepository) {
        this.settings = settings;
        this.docStore = docStore;
        this.agent = agent;
        this.docRepository = docRepository;
    }

    /** 测试/向后兼容装配：不接 OS 回源层，清单只用本地 DocStore。 */
    public QaService(AiSettings settings, DocStore docStore, ToolAgent agent) {
        this(settings, docStore, agent, null);
    }

    /** 问答结果。字段对齐 Python 的 {@code QaResult}（{@code /chat} 的 {@code data} 就是 {@link #toDict()}）。 */
    public static final class QaResult {

        private final String answer;
        private final List<Map<String, Object>> trace;
        private final List<Map<String, Object>> citations;
        private final List<Map<String, Object>> scope;
        private final Map<String, Object> llm;
        private final String stoppedReason;
        private final String error;

        public QaResult(
                String answer,
                List<Map<String, Object>> trace,
                List<Map<String, Object>> citations,
                List<Map<String, Object>> scope,
                Map<String, Object> llm,
                String stoppedReason,
                String error) {
            this.answer = answer;
            this.trace = trace;
            this.citations = citations == null ? List.of() : citations;
            this.scope = scope;
            this.llm = llm;
            this.stoppedReason = stoppedReason;
            this.error = error;
        }

        public String getAnswer() {
            return answer;
        }

        public List<Map<String, Object>> getTrace() {
            return trace;
        }

        /**
         * 结构化引用表：{@code index / doc_id / filename / page_no / snippet / score}，顺序 = 编号顺序。
         *
         * <p>前端用它把答案里的 {@code [1]} 变成"跳到某附件第 N 页"的链接；
         * 模型没有引用任何文档时是空列表（不是 {@code null}）。
         */
        public List<Map<String, Object>> getCitations() {
            return citations;
        }

        public List<Map<String, Object>> getScope() {
            return scope;
        }

        public Map<String, Object> getLlm() {
            return llm;
        }

        public String getStoppedReason() {
            return stoppedReason;
        }

        public String getError() {
            return error;
        }

        /** 对齐 Python 的 {@code QaResult.to_dict()}（{@code api.py} 的 {@code /chat} 直接返回它）。 */
        public Map<String, Object> toDict() {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("answer", answer);
            out.put("trace", trace);
            out.put("scope", scope);
            out.put("llm", llm);
            out.put("stopped_reason", stoppedReason);
            out.put("error", error);
            // ⚠️ 新增字段一律**追加在末尾**：既有键的名字、顺序、语义都不动，
            // 老调用方（主系统）按 key 取值，加字段对它完全透明。
            out.put("citations", citations);
            return out;
        }
    }

    /** 组装结果：给模型的消息、本次问答覆盖的文档（scope note 用）、以及精简后的 scope。 */
    public record BuiltMessages(
            List<Map<String, Object>> messages,
            List<Map<String, Object>> docs,
            List<Map<String, Object>> scope) {
    }

    /**
     * 回答一个关于已上传文档的问题。
     *
     * @param docIds    限定检索范围；为空则用全部文档
     * @param history   历史问答（只回放 user/assistant 纯文本，截断到最近 6 轮）
     * @param maxRounds 工具调用轮数上限；null 取 {@link ToolAgent#DEFAULT_MAX_ROUNDS}
     * @return 答案 + 调用轨迹 + <b>结构化引用表</b>（见 {@link CitationRegistry}，无引用时为空列表）
     */
    public QaResult ask(
            String question, List<String> docIds, List<Map<String, Object>> history, Integer maxRounds) {
        return ask(question, docIds, history, maxRounds, null);
    }

    /**
     * 回答一个问题（可选：走主系统的受控查询通道回答业务事实）。
     *
     * <p>⚠️ <b>不传 {@code bizQuery} 时行为与本版本前逐字节一致</b>（不含新工具、不含新提示词段落、
     * 没有文档时仍直接回"还没有可问答的文档"）——这是 §11.2 的"分批发版"要求，也是回归验收项。
     *
     * <p>传了 {@code bizQuery} 时有两处刻意的差异：
     * <ol>
     *   <li>system 提示词追加业务路由规则（{@link Prompts#buildBizQueryPrompt}），
     *       且工具清单里多出 {@code query_business_data}；</li>
     *   <li><b>没有已上传文档时也照常跑问答</b>：业务事实（"这个项目有几个附件"）本来就不来自文档，
     *       若沿用"没有文档就直接拒绝"，主系统开了通道也问不出任何项目/合同/付款的事实。</li>
     * </ol>
     *
     * @param docIds    限定检索范围；为空则用全部文档
     * @param history   历史问答（只回放 user/assistant 纯文本，截断到最近 6 轮）
     * @param maxRounds 工具调用轮数上限；null 取 {@link ToolAgent#DEFAULT_MAX_ROUNDS}
     * @param bizQuery  本次问答的受控查询通道（请求级，主系统在 {@code biz_query} 里给）；null＝未开通
     * @return 答案 + 调用轨迹 + <b>结构化引用表</b>（见 {@link CitationRegistry}，无引用时为空列表）
     */
    public QaResult ask(
            String question,
            List<String> docIds,
            List<Map<String, Object>> history,
            Integer maxRounds,
            BizQuerySpec bizQuery) {
        return ask(question, docIds, history, maxRounds, bizQuery, null);
    }

    /**
     * 问答（带<b>请求级作用域</b>）。
     *
     * <p>作用域是本次检索的<b>上界</b>：一路传给 {@code ToolAgent → Tools.search_documents}，
     * 与模型给的 {@code doc_id} 取交集（越界即空）。它与 {@code docIds} 的分工：
     * <ul>
     *   <li>{@code docIds}＝请求里显式给的文档清单（用于 system 提示词里"本次范围"的清单）；</li>
     *   <li>{@code requestScope}＝完整的四维作用域（文档/附件/项目/密级），<b>只有它参与检索过滤</b>。</li>
     * </ul>
     * 两者同时给出时以 {@code requestScope} 过滤、以 {@code docIds ∪ scope.docIds()} 组清单，
     * 因此"老调用只传 docIds"的行为与改造前逐字节一致。
     *
     * @param requestScope 本次请求的作用域；{@code null} = 不加约束
     */
    public QaResult ask(
            String question,
            List<String> docIds,
            List<Map<String, Object>> history,
            Integer maxRounds,
            BizQuerySpec bizQuery,
            SearchScope requestScope) {

        long startedNanos = System.nanoTime();
        String q = question == null ? "" : question.strip();
        if (q.isEmpty()) {
            return new QaResult(
                    "> ⚠️ 请先输入问题。",
                    List.of(),
                    List.of(),
                    List.of(),
                    Map.of(),
                    "done",
                    "问题为空");
        }

        List<Map<String, Object>> docs = scopedDocs(docIds, requestScope);
        if (docs.isEmpty() && bizQuery == null) {
            return new QaResult(NO_DOC_ANSWER, List.of(), List.of(), List.of(), Map.of(), "done", "没有可用文档");
        }

        // 引用表**每次问答新建一份**：工具是单例，编号是请求级状态，绝不能放进 Bean/static/ThreadLocal
        CitationRegistry citations = new CitationRegistry();

        BuiltMessages built = buildQaMessages(q, docs, history, bizQuery);
        // P0-1：单轮对话的超时用**每模型超时**（chat 150s），不是网关兜底的 300s。
        // 不变式：它必须 < 调用方（主系统→AI）的 180s，否则"用户已超时、槽位仍被占用"。
        ToolAgent.AgentResult result = agent.run(
                built.messages(),
                maxRounds == null ? ToolAgent.DEFAULT_MAX_ROUNDS : maxRounds,
                settings.getLimits().getChatTimeoutSeconds() > 0
                        ? settings.getLimits().getChatTimeoutSeconds()
                        : (double) Math.max(1, settings.getGateway().getTimeoutSeconds()),
                citations,
                bizQuery,
                requestScope);

        String answer = result.getText();
        if (answer == null || answer.isEmpty()) {
            if ("error".equals(result.getStoppedReason())) {
                answer = "> ⚠️ **问答失败**：`" + result.getError() + "`\n>\n"
                        + "> 排查：① 推理服务是否可达（`/health?with_llm=true`）　"
                        + "② `LLM_TIMEOUT` 是否偏小　③ 模型名是否正确";
            } else if ("max_rounds".equals(result.getStoppedReason())) {
                answer = "> ⚠️ 已达到工具调用轮数上限，仍未给出结论。\n>\n"
                        + "> 可尝试：把问题问得更具体、指定某一份文档，或调大 `LLM_MAX_TOKENS`。";
            } else {
                answer = "> ⚠️ " + Prompts.EMPTY_OUTPUT_HINT;
            }
        }

        Map<String, Object> llm = new LinkedHashMap<>();
        llm.put("ok", !"error".equals(result.getStoppedReason()));
        llm.put("model", settings.getLlm().getModel());
        llm.put("rounds", result.getRounds());
        llm.put("prompt_tokens", result.getPromptTokens());
        llm.put("completion_tokens", result.getCompletionTokens());
        llm.put("tool_calls", result.getTrace().size());
        llm.put("elapsed", ToolAgent.round2((System.nanoTime() - startedNanos) / 1_000_000_000.0));

        return new QaResult(
                answer,
                result.traceMaps(),
                citations.toList(),
                built.scope(),
                llm,
                result.getStoppedReason(),
                result.getError());
    }

    /** 便捷入口（全默认）。 */
    public QaResult ask(String question, List<String> docIds, List<Map<String, Object>> history) {
        return ask(question, docIds, history, null);
    }

    /**
     * 组装问答消息列表（对应 Python 的 {@code qa.build_messages(question, doc_ids, history)}）。
     *
     * <p>⚠️ 只允许<b>一条 system 消息</b>，且必须在最前面。
     * 实测该推理服务（vLLM + Qwen3 模板）遇到第二条 system 会直接 400：
     * {@code "System message must be at the beginning."}
     * 因此把"角色铁律"与"文档清单"合并进同一条 system。
     *
     * <p>⚠️ <b>不要加 {@code buildQaMessages(String, List<String>, List<Map>)} 重载</b>：
     * 泛型擦除后它与本方法签名相同（都是 {@code (String, List, List)}），编译不过。
     * Python 没这个问题（鸭子类型），Java 必须区分开——要按 docIds 组装就先自己调
     * {@link #scopedDocs(List, SearchScope)} 再传进来。
     */
    public BuiltMessages buildQaMessages(
            String question, List<Map<String, Object>> docs, List<Map<String, Object>> history) {
        return buildQaMessages(question, docs, history, null);
    }

    /**
     * 组装问答消息列表（带 P2 受控查询通道）。
     *
     * <p>⚠️ 业务路由段落**只在 {@code bizQuery != null} 时**拼进 system：提示词里提到一个没注册的工具，
     * 等于教模型去调用不存在的东西（§11.2"不传 biz_query 不注册该工具"）。不传时本方法产出的
     * system 内容与老版本逐字节相同。
     *
     * @param bizQuery 本次问答的受控查询通道；null＝未开通（不追加任何业务路由段落）
     */
    public BuiltMessages buildQaMessages(
            String question,
            List<Map<String, Object>> docs,
            List<Map<String, Object>> history,
            BizQuerySpec bizQuery) {

        String systemContent = Prompts.QA_SYSTEM_PROMPT
                + (bizQuery == null ? "" : "\n\n" + Prompts.buildBizQueryPrompt(bizQuery.entities()))
                + "\n\n" + Prompts.buildDocScopeNote(docs);
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(systemMessage(systemContent));

        // 只回放纯文本历史（见类注释）；截断到最近 N 轮
        List<Map<String, Object>> items = history == null ? List.of() : history;
        int from = Math.max(0, items.size() - MAX_HISTORY_TURNS * 2);
        for (Map<String, Object> item : items.subList(from, items.size())) {
            String role = item == null ? null : asText(item.get("role"));
            String content = item == null ? "" : asText(item.get("content")).strip();
            if (("user".equals(role) || "assistant".equals(role)) && !content.isEmpty()) {
                messages.add(roleMessage(role, content));
            }
        }

        messages.add(roleMessage("user", question));
        return new BuiltMessages(messages, docs, scopeOf(docs));
    }

    /** 作用域内的文档（元信息）。{@code docIds} 为空表示全部。 */
    public List<Map<String, Object>> scopedDocs(List<String> docIds) {
        return scopedDocs(docIds, null);
    }

    /**
     * 作用域内的文档（元信息）。
     *
     * <p>{@code requestScope} 只用来把清单收窄到"请求作用域里点名的那些文档"：
     * 作用域给了 {@code doc_ids} 时，清单取"显式 {@code docIds} ∩ 作用域 doc_ids"
     * （一方为空即取另一方），因此：
     * <ul>
     *   <li>老调用（只传 {@code docIds}）→ 行为与改造前一致；</li>
     *   <li>只传作用域 → 清单就是作用域点名的文档；</li>
     *   <li>都不传 → 全部文档（不含权限判断，权限由主系统的 scope_token 决定）。</li>
     * </ul>
     */
    public List<Map<String, Object>> scopedDocs(List<String> docIds, SearchScope requestScope) {
        // M2（无状态化）：清单 OS 驱动（任意副本一致）；未接/失败时回落本地 DocStore
        List<Map<String, Object>> docs = docRepository != null
                ? docRepository.listMetas()
                : (docStore == null ? List.of() : docStore.list());
        if (docs == null) {
            return List.of();
        }
        Set<String> keep = new LinkedHashSet<>();
        if (docIds != null) {
            docIds.stream().filter(id -> id != null && !id.isBlank()).forEach(id -> keep.add(id.strip()));
        }
        Set<String> bound = requestScope == null ? Set.of() : requestScope.docIds();
        if (!bound.isEmpty()) {
            if (keep.isEmpty()) {
                keep.addAll(bound);
            } else {
                keep.retainAll(bound);
            }
        }
        if (keep.isEmpty()) {
            return docs;
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> doc : docs) {
            if (doc != null && keep.contains(asText(doc.get("doc_id")))) {
                out.add(doc);
            }
        }
        return out;
    }

    /** 响应里的 scope：只暴露 doc_id 与文件名。 */
    private static List<Map<String, Object>> scopeOf(List<Map<String, Object>> docs) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> doc : docs) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("doc_id", asText(doc.get("doc_id")));
            item.put("filename", asText(doc.get("filename")));
            out.add(item);
        }
        return out;
    }

    private static Map<String, Object> systemMessage(String content) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "system");
        message.put("content", content);
        return message;
    }

    private static Map<String, Object> roleMessage(String role, String content) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", role);
        message.put("content", content);
        return message;
    }

    private static String asText(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
