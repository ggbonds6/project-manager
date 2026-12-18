package com.pmgt.ai.module.retrieval;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link DocMetaStore} 的<b>缓存穿透</b>行为（本地缓存 → 远端回源 → 写回缓存）。
 *
 * <p>为什么需要这一层：{@code work/doc-meta.json} 是<b>每实例</b>的读缓存，
 * 而真相在 OpenSearch 产物索引（{@code pm-ai-docs}）的顶层 keyword 字段里。
 * 少了回源这一步，在副本 B 上跑 reindex 就会读到空元数据 →
 * 切片 {@code project_id} 被写成空 → {@link SearchScope} 按"缺失即越界"整份排除。
 * 少了"写回"，每检索一次都要多打一轮远端 → 热路径被网络放大。
 */
class DocMetaStoreRemoteTest {

    @TempDir
    Path tmp;

    /** 记录调用次数与请求的 docId，便于断言"只回源缺的那几个"。 */
    private static final class StubRemote implements DocMetaStore.RemoteMetaSource {

        final Map<String, DocMeta> facts = new LinkedHashMap<>();
        final List<Collection<String>> calls = new ArrayList<>();
        RuntimeException blowUp;

        StubRemote with(String docId, DocMeta meta) {
            facts.put(docId, meta);
            return this;
        }

        @Override
        public DocMeta get(String docId) {
            return facts.get(docId);
        }

        @Override
        public Map<String, DocMeta> getAll(Collection<String> docIds) {
            if (blowUp != null) {
                throw blowUp;
            }
            calls.add(new ArrayList<>(docIds));
            Map<String, DocMeta> out = new LinkedHashMap<>();
            for (String docId : docIds) {
                DocMeta meta = facts.get(docId);
                if (meta != null && !meta.isEmpty()) {
                    out.put(docId, meta);
                }
            }
            return out;
        }
    }

    private static DocMeta meta(String projectId, String phaseCode) {
        return new DocMeta("att-" + projectId, projectId, phaseCode, "INTERNAL", "CONTRACT",
                "upload-task", "2026-11-05T10:00:00Z");
    }

    @Test
    @DisplayName("resolveAll：本地缺的批量回源一次 + 写回缓存（下次零网络）")
    void resolveAllFetchesMissingOnceAndCaches() {
        DocMetaStore store = new DocMetaStore(tmp);
        store.put("local-doc", meta("proj-1", "PHASE-1"));
        StubRemote remote = new StubRemote()
                .with("remote-a", meta("proj-2", "PHASE-2"))
                .with("remote-b", meta("proj-3", "PHASE-3"));
        store.withRemote(remote);

        Map<String, DocMeta> resolved = store.resolveAll(List.of("local-doc", "remote-a", "remote-b"));

        assertEquals(3, resolved.size());
        assertEquals("proj-1", resolved.get("local-doc").projectId());
        assertEquals("proj-2", resolved.get("remote-a").projectId());
        assertEquals(1, remote.calls.size(), "一次批量回源，不能逐条打");
        assertEquals(List.of("remote-a", "remote-b"), remote.calls.get(0), "只请求本地没有的 docId");

        // 写回：同一实例再查不联网
        Map<String, DocMeta> second = store.resolveAll(List.of("local-doc", "remote-a", "remote-b"));
        assertEquals(3, second.size());
        assertEquals(1, remote.calls.size(), "命中缓存后不应再回源");

        // 落盘：换一个实例（模拟重启/另一个读路径）也能读到
        DocMetaStore reopened = new DocMetaStore(tmp);
        assertEquals("proj-3", reopened.get("remote-b").projectId(), "回源结果必须写进 doc-meta.json");
    }

    @Test
    @DisplayName("本地已命中就不回源：同一 docId 不会被远端覆盖")
    void localWinsOverRemote() {
        DocMetaStore store = new DocMetaStore(tmp);
        store.put("doc-1", meta("proj-local", "PHASE-1"));
        StubRemote remote = new StubRemote().with("doc-1", meta("proj-remote", "PHASE-9"));
        store.withRemote(remote);

        Map<String, DocMeta> resolved = store.resolveAll(List.of("doc-1"));

        assertEquals("proj-local", resolved.get("doc-1").projectId());
        assertTrue(remote.calls.isEmpty(), "本地命中时不该产生任何远端调用");
    }

    @Test
    @DisplayName("远端故障只降级：抛异常/返回空都不影响本次调用，也不写坏本地文件")
    void remoteFailureDegradesQuietly() {
        DocMetaStore store = new DocMetaStore(tmp);
        store.put("doc-1", meta("proj-1", "PHASE-1"));
        StubRemote remote = new StubRemote();
        remote.blowUp = new IllegalStateException("opensearch down");
        store.withRemote(remote);

        Map<String, DocMeta> resolved = store.resolveAll(List.of("doc-1", "doc-2"));

        assertEquals(1, resolved.size(), "回源失败时按本地缓存处理（少召回，不失败）");
        assertEquals("proj-1", resolved.get("doc-1").projectId());
        assertEquals(1, store.size(), "失败不能凭空写出半份元数据");
    }

    @Test
    @DisplayName("远端没有这条元数据 ⇒ get 返回 EMPTY（不编造，也不把空串当成\"无归属\"之外的结论）")
    void missingEverywhereReturnsEmpty() {
        DocMetaStore store = new DocMetaStore(tmp).withRemote(new StubRemote());
        DocMeta found = store.get("nowhere");
        assertNotNull(found);
        assertTrue(found.isEmpty());
    }

    @Test
    @DisplayName("没挂远端（local-only 部署）时行为与改造前一致")
    void localOnlyBehavesAsBefore() {
        DocMetaStore store = new DocMetaStore(tmp);
        store.put("doc-1", meta("proj-1", "PHASE-1"));
        assertEquals(1, store.resolveAll(List.of("doc-1", "doc-2")).size());
        assertTrue(store.get("doc-2").isEmpty());
    }

    @Test
    @DisplayName("删除级联：remove 后 size 与磁盘都少一条（否则指标只增不减）")
    void removeShrinksStore() {
        DocMetaStore store = new DocMetaStore(tmp);
        store.put("doc-1", meta("proj-1", "PHASE-1"));
        store.put("doc-2", meta("proj-2", "PHASE-2"));
        assertEquals(2, store.size());

        assertTrue(store.remove("doc-1"));
        assertEquals(1, store.size());
        assertEquals(1, new DocMetaStore(tmp).size(), "必须落盘，不能只改内存");

        assertFalse(store.remove("doc-1"), "重复删除返回 false，调用方据此判断是否需要补偿");
    }
}
