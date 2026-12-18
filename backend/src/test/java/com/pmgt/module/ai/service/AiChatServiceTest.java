package com.pmgt.module.ai.service;

import com.pmgt.common.security.AuthContext;
import com.pmgt.common.security.Role;
import com.pmgt.module.ai.TestTableInfoInitializer;
import com.pmgt.module.ai.client.AiServiceClient;
import com.pmgt.module.ai.client.AiUnavailableException;
import com.pmgt.module.ai.config.AiProperties;
import com.pmgt.module.ai.dto.AiChatRequest;
import com.pmgt.module.ai.dto.AiChatResponse;
import com.pmgt.module.ai.entity.AiAskLog;
import com.pmgt.module.ai.mapper.AiAskLogMapper;
import com.pmgt.module.ai.query.AiQueryScope;
import com.pmgt.module.ai.query.AiQueryUsageTracker;
import com.pmgt.module.ai.query.ScopeTokenService;
import com.pmgt.module.attach.entity.Attachment;
import com.pmgt.module.attach.mapper.AttachmentMapper;
import com.pmgt.module.log.service.OperationLogService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link AiChatService} 的主链路测试：作用域 → 代理 → 适配 → 留痕。
 *
 * <p>AI 服务用 Mockito 打桩，覆盖四条不能出错的路径：
 * 正常问答（含留痕落库）、AI 关闭、作用域内无可检索文档、AI 服务不可用（不降级）。
 *
 * <p>P2 追加两条：带 {@code biz_query}（含 scope_token 与用量留痕）、
 * 以及<b>配置为空时完全不发该字段</b>（§11.7 验收第 4 条的回归）。
 */
class AiChatServiceTest {

    private static final String SECRET = "unit-test-secret-0123456789abcdefghijklmnopqrstuvwxyz";

    private AiServiceClient ai;
    private AiScopeResolver scopeResolver;
    private AiAskLogMapper askLogMapper;
    private OperationLogService operationLogService;
    private ScopeTokenService scopeTokens;
    private AiQueryUsageTracker queryUsage;
    private AiChatService chatService;

    @BeforeEach
    void setUp() {
        // 附件索引回写会用到 MyBatis-Plus 的 lambda 元信息缓存，纯单测需要显式初始化
        TestTableInfoInitializer.init();
        AiProperties props = new AiProperties();
        props.setEnabled(true);
        ai = mock(AiServiceClient.class);
        scopeResolver = mock(AiScopeResolver.class);
        askLogMapper = mock(AiAskLogMapper.class);
        operationLogService = mock(OperationLogService.class);
        scopeTokens = new ScopeTokenService(SECRET, ScopeTokenService.MAX_TTL_SECONDS);
        queryUsage = new AiQueryUsageTracker();
        // V20 起 ask() 会按 conversation_id 从库里组装 history（historyOf → selectPage）。
        // 纯单测不接数据库，必须给一个空页；否则 selectPage 返回 null，historyOf 直接 NPE，
        // 用例失败信息会指向"分页为空"而不是它真正要验的东西（code-1.43 引入后这里是红的）。
        org.mockito.Mockito.when(askLogMapper.selectPage(
                        org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>());
        chatService = new AiChatService(props, ai, new AiAnswerAdapter(), scopeResolver,
                askLogMapper, mock(AttachmentMapper.class), operationLogService, scopeTokens, queryUsage);
    }

    /** 用给定配置建服务（用于验证"回调地址为空 → 不带 biz_query"）。 */
    private AiChatService serviceWith(AiProperties props) {
        return new AiChatService(props, ai, new AiAnswerAdapter(), scopeResolver,
                askLogMapper, mock(AttachmentMapper.class), operationLogService, scopeTokens, queryUsage);
    }

    private static AiProperties propsWith(String callbackUrl) {
        AiProperties props = new AiProperties();
        props.setEnabled(true);
        props.setQueryCallbackUrl(callbackUrl);
        return props;
    }

    @AfterEach
    void tearDown() {
        AuthContext.clear();
    }

    private static Attachment readyAttachment() {
        Attachment a = new Attachment();
        a.setId(11L);
        a.setFileName("中标通知书.pdf");
        a.setAiIndexStatus(AiScopeResolver.STATUS_READY);
        a.setAiDocId("docA");
        return a;
    }

    private static Map<String, Object> aiAnswer() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("answer", "中标金额为 7,182,700.00 元 [1]");
        data.put("citations", List.of(Map.of("index", 1, "doc_id", "docA",
                "filename", "中标通知书.pdf", "page_no", 1, "snippet", "人民币 7,182,700.00 元", "score", 0.93)));
        data.put("trace", List.of(Map.of("name", "search_documents", "brief", "命中 1 段：中标通知书.pdfP1",
                "elapsed", 0.31)));
        data.put("stopped_reason", "done");
        data.put("error", "");
        return data;
    }

    @Test
    void 正常问答把作用域换算结果传给AI并写留痕() {
        AuthContext.set(new AuthContext.Current(9L, "zhangsan", "张三", Role.MANAGER));
        when(scopeResolver.resolveForChat(null, List.of(11L)))
                .thenReturn(new AiScopeResolver.ChatScope(null, null, List.of(11L), List.of(11L), List.of("docA")));
        when(scopeResolver.selectByIds(any())).thenReturn(List.of(readyAttachment()));
        when(scopeResolver.accessibleProjectIds()).thenReturn(List.of(1L, 2L));
        // 点名项目时：**范围 = 自身 + 祖先 + 直接子项目**（与文档检索同一套集合）。
        // 这里显式给两个 id，用来锁住"系统数据范围必须与检索范围一致"这条回归。
        when(scopeResolver.scopeProjectIds(1L)).thenReturn(List.of(1L, 2L));
        when(ai.chat(eq("中标金额是多少？"), eq(List.of("docA")), eq(null), eq(5), any())).thenReturn(aiAnswer());

        AiChatRequest request = new AiChatRequest();
        request.setQuestion("中标金额是多少？");
        request.setAttachmentIds(List.of(11L));
        request.setTopK(5);

        AiChatResponse response = chatService.ask(request);

        // 契约字段
        assertEquals("中标金额为 7,182,700.00 元 [1]", response.getAnswer());
        assertEquals(1, response.getCitations().size());
        // 关键：attachmentId 由主系统回填
        assertEquals(11L, response.getCitations().get(0).getAttachmentId());
        assertFalse(response.isDegraded());
        assertTrue(response.getSystemData().isEmpty());
        assertTrue(response.getElapsedMs() >= 0);
        assertTrue(response.getConversationId() != null && !response.getConversationId().isBlank());

        // 留痕：ai_ask_log 必须落库（审计硬要求），并带上实际作用域
        ArgumentCaptor<AiAskLog> captor = ArgumentCaptor.forClass(AiAskLog.class);
        verify(askLogMapper).insert(captor.capture());
        AiAskLog log = captor.getValue();
        assertEquals(9L, log.getUserId());
        assertEquals("张三", log.getUserName());
        assertEquals("中标金额是多少？", log.getQuestion());
        assertEquals("11", log.getAttachmentIds());
        assertEquals("docA", log.getDocIds());
        assertEquals(1, log.getCitedCount());
        assertEquals(0, log.getDegraded());
        // P2：本次没有发生受控查询 → 0 次、entity 为空（null 而不是空串）
        assertEquals(0, log.getBizQueryCount());
        assertNull(log.getBizEntities());
        // 沿用既有 operate_log 留痕
        verify(operationLogService).log(eq("PROJECT"), eq(null), eq("AI_ASK"), any());
    }

    @Test
    void AI开关关闭时直接报明确错误不调用AI服务() {
        AiProperties off = new AiProperties();
        off.setEnabled(false);
        AiChatService disabled = new AiChatService(off, ai, new AiAnswerAdapter(), scopeResolver,
                askLogMapper, mock(AttachmentMapper.class), operationLogService, scopeTokens, queryUsage);

        AiChatRequest request = new AiChatRequest();
        request.setQuestion("问题");

        AiUnavailableException e = assertThrows(AiUnavailableException.class, () -> disabled.ask(request));

        assertTrue(e.getMessage().contains("关闭"), e.getMessage());
        verify(ai, never()).chat(any(), anyList(), any(), any(), any());
    }

    @Test
    void 作用域内没有可检索文档时给明确答复且不调用AI() {
        // 请求带 projectId=1，打桩必须匹配同一组参数（否则 Mockito 返回 null）
        when(scopeResolver.resolveForChat(1L, null))
                .thenReturn(new AiScopeResolver.ChatScope(1L, "项目一", List.of(), List.of(), List.of()));

        AiChatRequest request = new AiChatRequest();
        request.setQuestion("项目预算多少？");
        request.setProjectId(1L);

        AiChatResponse response = chatService.ask(request);

        // 不是错误，而是"合法的没东西可查"；但绝不能把空范围当成"检索全部"传给 AI
        assertTrue(response.getAnswer().contains("还没有可用于问答的文档"), response.getAnswer());
        assertTrue(response.getAnswer().contains("项目一"));
        assertTrue(response.getCitations().isEmpty());
        verify(ai, never()).chat(any(), anyList(), any(), any(), any());
        verify(askLogMapper).insert(any(AiAskLog.class));
    }

    @Test
    void AI服务不可用时抛503且不降级成未找到() {
        when(scopeResolver.resolveForChat(null, List.of(11L)))
                .thenReturn(new AiScopeResolver.ChatScope(null, null, List.of(11L), List.of(11L), List.of("docA")));
        when(scopeResolver.selectByIds(any())).thenReturn(List.of(readyAttachment()));
        when(scopeResolver.accessibleProjectIds()).thenReturn(List.of(1L, 2L));
        when(ai.chat(any(), anyList(), any(), any(), any()))
                .thenThrow(new AiUnavailableException("连接失败（http://127.0.0.1:8100）：Connection refused"));

        AiChatRequest request = new AiChatRequest();
        request.setQuestion("中标金额是多少？");
        request.setAttachmentIds(List.of(11L));

        AiUnavailableException e = assertThrows(AiUnavailableException.class, () -> chatService.ask(request));

        assertEquals(503, e.getCode());
        assertTrue(e.getMessage().contains("AI 服务不可用"));
        assertFalse(e.getMessage().contains("未找到"), "绝不能把不可用说成没找到");
        // 失败也要留痕：审计上"问过但失败了"同样是事实
        verify(askLogMapper).insert(any(AiAskLog.class));
    }

    @Test
    void 作用域被拒绝时不调用AI且不留痕() {
        when(scopeResolver.resolveForChat(null, List.of(99L)))
                .thenThrow(new AiScopeDeniedException("无权访问或不可问答的作用域：附件 99 不存在或已删除"));

        AiChatRequest request = new AiChatRequest();
        request.setQuestion("问题");
        request.setAttachmentIds(List.of(99L));

        AiScopeDeniedException e = assertThrows(AiScopeDeniedException.class, () -> chatService.ask(request));

        assertEquals(403, e.getCode());
        verify(ai, never()).chat(any(), anyList(), any(), any(), any());
        verify(askLogMapper, never()).insert(any(AiAskLog.class));
    }

    @Test
    void 空问题被拒绝() {
        AiChatRequest request = new AiChatRequest();
        request.setQuestion("   ");

        assertThrows(com.pmgt.common.exception.BizException.class, () -> chatService.ask(request));
        verify(askLogMapper, times(0)).insert(any(AiAskLog.class));
    }

    // ══════════════════════════════════════════════════════════════════
    // P2：受控查询通道（§11.2 / §11.6）
    // ══════════════════════════════════════════════════════════════════

    @Test
    void 下发biz_query含回调地址短时效令牌与entity清单() {
        AuthContext.set(new AuthContext.Current(9L, "zhangsan", "张三", Role.MANAGER));
        when(scopeResolver.resolveForChat(1L, null))
                .thenReturn(new AiScopeResolver.ChatScope(1L, "项目一", List.of(), List.of(), List.of("docA")));
        when(scopeResolver.selectByIds(any())).thenReturn(List.of(readyAttachment()));
        // 点名项目时授权「自身+子项目」：与文档检索同一套集合（否则系统数据查不到子项目的发票/付款）
        when(scopeResolver.scopeProjectIds(1L)).thenReturn(List.of(1L, 2L));
        when(ai.chat(any(), anyList(), any(), any(), any())).thenReturn(aiAnswer());

        AiChatRequest request = new AiChatRequest();
        request.setQuestion("这个项目有几个阶段附件？");
        request.setProjectId(1L);
        chatService.ask(request);

        ArgumentCaptor<Map<String, Object>> captor = bizQueryCaptor();
        verify(ai).chat(eq("这个项目有几个阶段附件？"), eq(List.of("docA")), eq(null), eq(null), captor.capture());
        Map<String, Object> bizQuery = captor.getValue();
        assertNotNull(bizQuery, "配置了回调地址就必须下发 biz_query");
        // MS2 起默认值改走稳定域名（网关 :8180 只收 HTTPS；自签证书由 AI 侧 trust-all 兜住）
        assertEquals("https://app.lhim.com:8180/api/ai/query", bizQuery.get("url"));
        assertEquals(List.of("projects", "contracts", "payments", "phases", "attachments", "stats"), bizQuery.get("entities"));
        // scope_token 必须是主系统签发、可被自己解析回来的短时效令牌，且范围收窄到提问的项目
        String token = (String) bizQuery.get("scope_token");
        AiQueryScope scope = scopeTokens.parse(token);
        assertEquals(9L, scope.userId());
        assertEquals("张三", scope.userName());
        assertEquals(List.of(1L, 2L), scope.projects(),
                "点名项目时授权的是「自身+子项目」，必须与文档检索范围一致（否则系统数据查不到子项目的发票/付款）");
    }

    @Test
    void 下发的令牌有效期必须覆盖整轮问答的超时链() {
        // 回归：token 定得比一轮问答短时，问答后段的回调会 401，模型会把"授权过期"
        // 说成"无权查看/系统里没有"——答案直接错。要求：有效期 > 前端 180s 的问答超时。
        AuthContext.set(new AuthContext.Current(9L, "zhangsan", "张三", Role.MANAGER));
        when(scopeResolver.resolveForChat(1L, null))
                .thenReturn(new AiScopeResolver.ChatScope(1L, "项目一", List.of(), List.of(), List.of("docA")));
        when(scopeResolver.selectByIds(any())).thenReturn(List.of(readyAttachment()));
        when(ai.chat(any(), anyList(), any(), any(), any())).thenReturn(aiAnswer());

        AiChatRequest request = new AiChatRequest();
        request.setQuestion("这个项目有几个阶段附件？");
        request.setProjectId(1L);
        chatService.ask(request);

        ArgumentCaptor<Map<String, Object>> captor = bizQueryCaptor();
        verify(ai).chat(any(), anyList(), any(), any(), captor.capture());
        String token = (String) captor.getValue().get("scope_token");

        long remainingMs = expiryOf(token) - System.currentTimeMillis();
        assertTrue(remainingMs > 180_000L,
                "令牌剩余有效期必须大于前端 180s 的问答超时，实际 " + remainingMs + "ms");
        assertTrue(remainingMs <= 300_000L + 2_000L,
                "有效期满打满算不得超过上限 300s，实际 " + remainingMs + "ms");
    }

    private static long expiryOf(String token) {
        javax.crypto.SecretKey key = io.jsonwebtoken.security.Keys
                .hmacShaKeyFor(SECRET.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return io.jsonwebtoken.Jwts.parser().verifyWith(key).build()
                .parseSignedClaims(token).getPayload().getExpiration().getTime();
    }

    @Test
    void 没点名项目时授权该用户可访问的全部项目() {
        AuthContext.set(new AuthContext.Current(9L, "zhangsan", "张三", Role.MANAGER));
        when(scopeResolver.resolveForChat(null, List.of(11L)))
                .thenReturn(new AiScopeResolver.ChatScope(null, null, List.of(11L), List.of(11L), List.of("docA")));
        when(scopeResolver.selectByIds(any())).thenReturn(List.of(readyAttachment()));
        when(scopeResolver.accessibleProjectIds()).thenReturn(List.of(1L, 2L, 3L));
        when(ai.chat(any(), anyList(), any(), any(), any())).thenReturn(aiAnswer());

        AiChatRequest request = new AiChatRequest();
        request.setQuestion("全部项目预算多少？");
        request.setAttachmentIds(List.of(11L));
        chatService.ask(request);

        ArgumentCaptor<Map<String, Object>> captor = bizQueryCaptor();
        verify(ai).chat(any(), anyList(), any(), any(), captor.capture());
        AiQueryScope scope = scopeTokens.parse((String) captor.getValue().get("scope_token"));
        assertEquals(List.of(1L, 2L, 3L), scope.projects());
    }

    @Test
    void 回调地址为空时不带biz_query字段() {
        // §11.2：不传 biz_query 时 AI 侧不注册工具，行为与引入 P2 前完全一致
        AuthContext.set(new AuthContext.Current(9L, "zhangsan", "张三", Role.MANAGER));
        AiChatService disabled = serviceWith(propsWith("   "));
        when(scopeResolver.resolveForChat(null, List.of(11L)))
                .thenReturn(new AiScopeResolver.ChatScope(null, null, List.of(11L), List.of(11L), List.of("docA")));
        when(scopeResolver.selectByIds(any())).thenReturn(List.of(readyAttachment()));
        when(ai.chat(any(), anyList(), any(), any(), any())).thenReturn(aiAnswer());

        AiChatRequest request = new AiChatRequest();
        request.setQuestion("中标金额是多少？");
        request.setAttachmentIds(List.of(11L));
        disabled.ask(request);

        ArgumentCaptor<Map<String, Object>> captor = bizQueryCaptor();
        verify(ai).chat(any(), anyList(), any(), any(), captor.capture());
        assertNull(captor.getValue(), "回调地址为空必须发 null（由 AiServiceClient 保证不下发该字段）");
        // 也不该为此去查"可访问项目"
        verify(scopeResolver, never()).accessibleProjectIds();
        // 留痕：0 次系统查询
        ArgumentCaptor<AiAskLog> logCaptor = ArgumentCaptor.forClass(AiAskLog.class);
        verify(askLogMapper).insert(logCaptor.capture());
        assertEquals(0, logCaptor.getValue().getBizQueryCount());
        assertNull(logCaptor.getValue().getBizEntities());
    }

    @Test
    void 把本次问答的系统查询次数与entity写进留痕() {
        AuthContext.set(new AuthContext.Current(9L, "zhangsan", "张三", Role.MANAGER));
        when(scopeResolver.resolveForChat(null, List.of(11L)))
                .thenReturn(new AiScopeResolver.ChatScope(null, null, List.of(11L), List.of(11L), List.of("docA")));
        when(scopeResolver.selectByIds(any())).thenReturn(List.of(readyAttachment()));
        when(scopeResolver.accessibleProjectIds()).thenReturn(List.of(1L, 2L));
        // 模拟 AI 侧在推理过程中回调主系统：用同一枚 scope_token 查了 3 次
        when(ai.chat(any(), anyList(), any(), any(), any())).thenAnswer(inv -> {
            Map<String, Object> bizQuery = inv.getArgument(4);
            AiQueryScope scope = scopeTokens.parse((String) bizQuery.get("scope_token"));
            queryUsage.record(scope.jti(), "stats");
            queryUsage.record(scope.jti(), "stats");
            queryUsage.record(scope.jti(), "projects");
            return aiAnswer();
        });

        AiChatRequest request = new AiChatRequest();
        request.setQuestion("这个项目有几个阶段附件？");
        request.setAttachmentIds(List.of(11L));
        chatService.ask(request);

        ArgumentCaptor<AiAskLog> captor = ArgumentCaptor.forClass(AiAskLog.class);
        verify(askLogMapper).insert(captor.capture());
        assertEquals(3, captor.getValue().getBizQueryCount(), "用了几次系统查询");
        assertEquals("stats,projects", captor.getValue().getBizEntities(), "查了哪些 entity（去重）");
        // 问答结束后清理计数，避免长期驻留
        assertEquals(0, queryUsage.size());
    }

    @Test
    void 本地没计到数时从toolTrace兜底计数() {
        // 双机 + 负载均衡：签发与回调可能不在同一台 JVM，本地计数会是 0。
        // 这时至少要把"用过系统数据"的次数记下来（entity 未知）。
        AuthContext.set(new AuthContext.Current(9L, "zhangsan", "张三", Role.MANAGER));
        when(scopeResolver.resolveForChat(null, List.of(11L)))
                .thenReturn(new AiScopeResolver.ChatScope(null, null, List.of(11L), List.of(11L), List.of("docA")));
        when(scopeResolver.selectByIds(any())).thenReturn(List.of(readyAttachment()));
        when(scopeResolver.accessibleProjectIds()).thenReturn(List.of(1L));
        Map<String, Object> answer = aiAnswer();
        answer.put("trace", List.of(
                Map.of("name", "query_business_data", "brief", "entity=stats 返回 3 行", "elapsed", 0.2),
                Map.of("name", "search_documents", "brief", "命中 1 段", "elapsed", 0.3),
                Map.of("name", "query_business_data", "brief", "entity=projects 返回 1 行", "elapsed", 0.1)));
        when(ai.chat(any(), anyList(), any(), any(), any())).thenReturn(answer);

        AiChatRequest request = new AiChatRequest();
        request.setQuestion("问题");
        request.setAttachmentIds(List.of(11L));
        chatService.ask(request);

        ArgumentCaptor<AiAskLog> captor = ArgumentCaptor.forClass(AiAskLog.class);
        verify(askLogMapper).insert(captor.capture());
        assertEquals(2, captor.getValue().getBizQueryCount());
        assertNull(captor.getValue().getBizEntities(), "兜底只能拿到次数，entity 必须如实为空");
    }

    @Test
    void 令牌签发异常不让整次问答失败() {
        AuthContext.set(new AuthContext.Current(9L, "zhangsan", "张三", Role.MANAGER));
        when(scopeResolver.resolveForChat(null, List.of(11L)))
                .thenReturn(new AiScopeResolver.ChatScope(null, null, List.of(11L), List.of(11L), List.of("docA")));
        when(scopeResolver.selectByIds(any())).thenReturn(List.of(readyAttachment()));
        when(scopeResolver.accessibleProjectIds()).thenThrow(new IllegalStateException("库挂了"));
        when(ai.chat(any(), anyList(), any(), any(), any())).thenReturn(aiAnswer());

        AiChatRequest request = new AiChatRequest();
        request.setQuestion("中标金额是多少？");
        request.setAttachmentIds(List.of(11L));

        // 没有系统数据的问答仍有价值：AI 侧会如实说"系统数据没查到"，而不是整轮失败
        AiChatResponse response = chatService.ask(request);

        assertEquals("中标金额为 7,182,700.00 元 [1]", response.getAnswer());
        ArgumentCaptor<Map<String, Object>> captor = bizQueryCaptor();
        verify(ai).chat(any(), anyList(), any(), any(), captor.capture());
        assertNull(captor.getValue());
    }

    @Test
    void 超长doc_ids全量进CLOB列旧列按逗号边界截断不留失败() throws Exception {
        // 回归 2026-12-18：114 项目附件多 → doc_ids 拼接超 VARCHAR(2000) → YAS-02359 →
        // AI 已答完却在写留痕时整条 500，用户看到"调用失败"。
        // V26 修法：全量进 *_full CLOB 列（唯一审计事实源），旧列按逗号边界截断做预览。
        AuthContext.set(new AuthContext.Current(9L, "zhangsan", "张三", Role.MANAGER));
        // 300 个 32 位 docId：逗号拼接 ≈ 9900 字符，远超 2000
        java.util.List<String> manyDocIds = new java.util.ArrayList<>();
        for (int i = 0; i < 300; i++) {
            manyDocIds.add(String.format("doc%028d", i));
        }
        String fullJoined = String.join(",", manyDocIds);
        assertTrue(fullJoined.length() > 2000, "前置条件：拼接后必须超列宽");

        when(scopeResolver.resolveForChat(null, List.of(11L)))
                .thenReturn(new AiScopeResolver.ChatScope(null, null, List.of(11L), List.of(11L), manyDocIds));
        when(scopeResolver.selectByIds(any())).thenReturn(List.of(readyAttachment()));
        when(scopeResolver.accessibleProjectIds()).thenReturn(List.of(1L));
        when(scopeResolver.scopeProjectIds(1L)).thenReturn(List.of(1L));
        when(ai.chat(any(), anyList(), any(), any(), any())).thenReturn(aiAnswer());

        AiChatRequest request = new AiChatRequest();
        request.setQuestion("中标金额是多少？");
        request.setAttachmentIds(List.of(11L));
        request.setTopK(5);

        // 关键：整条问答不能因留痕超长而抛异常（旧代码此处 YAS-02359）
        AiChatResponse response = chatService.ask(request);
        assertEquals("中标金额为 7,182,700.00 元 [1]", response.getAnswer());

        ArgumentCaptor<AiAskLog> captor = ArgumentCaptor.forClass(AiAskLog.class);
        verify(askLogMapper).insert(captor.capture());
        AiAskLog log = captor.getValue();
        // ① 全量进 CLOB 列，审计事实源完整
        assertEquals(fullJoined, log.getDocIdsFull(), "doc_ids_full 必须存完整列表");
        // ② 旧列按逗号边界截断：长度 <= 2000，且是全量的一个前缀、结尾正好是个完整 docId（无半截）
        assertNotNull(log.getDocIds());
        assertTrue(log.getDocIds().length() <= 2000);
        assertTrue(fullJoined.startsWith(log.getDocIds()), "旧列必须是全量的前缀");
        assertTrue(manyDocIds.contains(log.getDocIds().substring(log.getDocIds().lastIndexOf(',') + 1)),
                "旧列结尾必须是完整 docId，不留半截");
        // ③ payload 不塞作用域数据（避免双事实源）——仍是 V21 的原结构
        assertNotNull(log.getAnswerPayload());
        com.fasterxml.jackson.databind.JsonNode root =
                new com.fasterxml.jackson.databind.ObjectMapper().readTree(log.getAnswerPayload());
        assertEquals(1, root.get("ver").asInt(), "payload 版本应恢复为 1");
        assertNull(root.get("scopeDocIds"), "payload 不应再存作用域数据");
        assertNull(root.get("scopeDocIdsTruncated"));
    }

    @SuppressWarnings("unchecked")
    private static ArgumentCaptor<Map<String, Object>> bizQueryCaptor() {
        return ArgumentCaptor.forClass(Map.class);
    }
}
