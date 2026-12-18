package com.pmgt.ai.module.retrieval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 文档过滤元数据的 side-car 存储：{@code workDir/doc-meta.json}（{@code docId → DocMeta}）。
 *
 * <p>为什么用文件而不是数据库：① 它和 {@code work/docs}、{@code work/vectors} 一样属于
 * "可重建的检索附属数据"，丢了重录即可，不该进主系统库；② 部署形态是单实例 AI 服务 + 挂卷，
 * 文件足够；③ 契约上"元数据的<b>事实源</b>在主系统的附件表"，这份文件是<b>检索副本</b>
 * （写入入口见 {@code PUT /documents/{docId}/meta}）。
 *
 * <p>并发：读写在 {@code synchronized} 里 + 临时文件原子替换（与 {@code DocStore} 同一套纪律），
 * 避免检索线程读到写了一半的 JSON。
 */
public class DocMetaStore {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(DocMetaStore.class);

    private final Path file;

    /** 远端共享元数据源（可空：local-only 部署或单测里都不挂）。 */
    private volatile RemoteMetaSource remote;

    /** 默认落 {@code workDir/doc-meta.json}；测试用 {@code @TempDir} 显式传路径。 */
    public DocMetaStore(Path workDir) {
        this.file = workDir.resolve("doc-meta.json");
    }

    public Path path() {
        return file;
    }

    /**
     * 挂上一个<b>共享元数据源</b>（无状态化补漏，2026-11-05）：
     * {@code work/doc-meta.json} 降级为"本实例的读缓存"，真相由 OS 产物索引（{@code pm-ai-docs}）
     * 的顶层 keyword 字段承担。
     *
     * <h2>为什么必须补这一层</h2>
     * <p>改造方案 §1.1 只列了三份本地状态（docs / tasks / vectors），漏了 {@code doc-meta.json}。
     * 它是<b>检索过滤</b>（项目作用域、密级）的唯一来源：一旦在副本 B 上跑 reindex，
     * {@code DocIndexer} 读到的是 B 的空元数据 → 切片里的 {@code project_id} 被写成空
     * → {@code SearchScope} 按"缺失即越界"把整份文档排除 → 用户看到"文档在、按项目查不到"，
     * 与改造前的数据隔离症状<b>一模一样</b>。反过来更糟：{@code persistToOs} 会拿空元数据
     * 覆盖 OS 里的正确值，错误因此<b>持久化</b>。
     *
     * <p>所以这里用"本地缓存 + 远端回源"（与 {@code DocRepository} 同一套纪律）：
     * 命中本地就零网络开销；未命中才回源，回源成功后写回本地缓存。
     */
    public DocMetaStore withRemote(RemoteMetaSource remote) {
        this.remote = remote;
        return this;
    }

    /**
     * 共享元数据源（由 OS 产物索引实现；local-only 部署不挂，行为与改造前一致）。
     * 只声明本类真正需要的两个动作，避免把 {@code OpenSearchIndex} 的整个面暴露进来。
     */
    public interface RemoteMetaSource {

        /** 单文档元数据；不存在返回 {@code null}。 */
        DocMeta get(String docId);

        /** 批量；只返回真有元数据的 docId。默认退化为逐个取。 */
        default Map<String, DocMeta> getAll(java.util.Collection<String> docIds) {
            Map<String, DocMeta> out = new LinkedHashMap<>();
            for (String docId : docIds) {
                DocMeta meta = get(docId);
                if (meta != null && !meta.isEmpty()) {
                    out.put(docId, meta);
                }
            }
            return out;
        }
    }

    /**
     * 单文档元数据：本地缓存 → 远端回源（成功即写回缓存）。
     * 两处都没有返回 {@link DocMeta#EMPTY}（不编造，也不抛错）。
     */
    public DocMeta get(String docId) {
        String key = docId == null ? "" : docId;
        Map<String, DocMeta> local = all();
        DocMeta cached = local.get(key);
        if (cached != null) {
            return cached;
        }
        DocMeta fetched = fetchQuietly(List.of(key)).get(key);
        return fetched == null ? DocMeta.EMPTY : fetched;
    }

    /**
     * 批量解析元数据（<b>reindex 的正确入口</b>）：本地缺的批量回源、一次写回缓存。
     *
     * <p>为什么不逐条 {@link #get}：一次重建要写几百份文档，逐条回源就是几百次 HTTP；
     * 而且每命中一条都会重写一次 {@code doc-meta.json}（整文件重写），开销与 O(n²) 同级。
     */
    public Map<String, DocMeta> resolveAll(java.util.Collection<String> docIds) {
        Map<String, DocMeta> local = all();
        if (remote == null || docIds == null || docIds.isEmpty()) {
            return local;
        }
        List<String> missing = docIds.stream()
                .filter(id -> id != null && !id.isBlank() && !local.containsKey(id))
                .distinct()
                .toList();
        if (missing.isEmpty()) {
            return local;
        }
        Map<String, DocMeta> fetched = fetchQuietly(missing);
        if (fetched.isEmpty()) {
            return local;
        }
        Map<String, DocMeta> merged = new LinkedHashMap<>(local);
        merged.putAll(fetched);
        try {
            write(merged);
        } catch (RuntimeException e) {
            // 回源成功但缓存写失败：不影响本次结果（调用方拿到的是完整 map），下次再回源即可
            log.warn("元数据回源后写缓存失败（不影响本次读取）：{}", e.getMessage());
        }
        return merged;
    }

    /** 回源（失败只 WARN：宁可这次少召回，也不让整次重建失败）。 */
    private Map<String, DocMeta> fetchQuietly(java.util.Collection<String> docIds) {
        if (remote == null) {
            return Map.of();
        }
        try {
            Map<String, DocMeta> fetched = remote.getAll(docIds);
            return fetched == null ? Map.of() : fetched;
        } catch (RuntimeException e) {
            log.warn("元数据回源失败（{} 个 docId：{}）：本次按本地缓存处理", docIds.size(), e.getMessage());
            return Map.of();
        }
    }

    /**
     * 全部<b>本地</b>元数据（每次调用重新读盘：元数据量小、变更来自运维接口，缓存反而会引入陈旧读）。
     *
     * <p>注意：这里刻意<b>不</b>合并远端全量——全库回源是一条 {@code _search}，
     * 挂在每次检索的热路径上不划算。需要"带上别的副本写的元数据"时用
     * {@link #resolveAll} 或 {@link #get}（按需回源）。
     */
    public synchronized Map<String, DocMeta> all() {
        if (!Files.isRegularFile(file)) {
            return Map.of();
        }
        try {
            JsonNode root = MAPPER.readTree(Files.readString(file, StandardCharsets.UTF_8));
            Map<String, DocMeta> out = new LinkedHashMap<>();
            if (root.isObject()) {
                root.fields().forEachRemaining(entry -> {
                    Map<String, Object> values = new LinkedHashMap<>();
                    entry.getValue().fields().forEachRemaining(field ->
                            values.put(field.getKey(), field.getValue().asText("")));
                    out.put(entry.getKey(), DocMeta.fromMap(values));
                });
            }
            return out;
        } catch (Exception e) {
            // 文件坏了当作"没有元数据"：检索会因"元数据缺失"把带约束的文档排除（宁可少召回，不可越界）
            return Map.of();
        }
    }

    /** 写入/覆盖一条元数据；返回是否新增（用于日志）。 */
    public synchronized boolean put(String docId, DocMeta meta) {
        if (docId == null || docId.isBlank()) {
            throw new IllegalArgumentException("docId 不能为空");
        }
        Map<String, DocMeta> current = new LinkedHashMap<>(all());
        boolean created = current.put(docId, meta == null ? DocMeta.EMPTY : meta) == null;
        write(current);
        return created;
    }

    /** 删除一条元数据；返回是否真的删掉了。 */
    public synchronized boolean remove(String docId) {
        Map<String, DocMeta> current = new LinkedHashMap<>(all());
        if (current.remove(docId) == null) {
            return false;
        }
        write(current);
        return true;
    }

    public synchronized int size() {
        return all().size();
    }

    private void write(Map<String, DocMeta> items) {
        try {
            Files.createDirectories(file.getParent());
            ObjectNode root = MAPPER.createObjectNode();
            for (Map.Entry<String, DocMeta> entry : items.entrySet()) {
                ObjectNode node = root.putObject(entry.getKey());
                entry.getValue().toMap().forEach((key, value) -> node.put(key, String.valueOf(value)));
            }
            Path tmp = Files.createTempFile(file.getParent(), "doc-meta-", ".tmp");
            Files.writeString(tmp, MAPPER.writeValueAsString(root), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("文档元数据写入失败：" + file, e);
        }
    }
}
