package com.pmgt.ai.common.web;

import com.pmgt.ai.common.config.AiSettings;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link WorkDirJanitor} 的<b>只清残留、不碰产物</b>语义（无状态化补漏，2026-11-05）。
 *
 * <p>两个方向都要钉住：
 * <ul>
 *   <li>该清的（超过 12 小时的上传暂存 / 页图）必须清掉——否则一台机器被反复打断几次
 *       就能把盘塞满，最终表现是"所有解析都失败"且报错指向不了真凶；</li>
 *   <li>不该碰的（{@code docs/}、{@code chunks/}、{@code vectors/}、{@code doc-meta.json}）
 *       一个都不能动——它们是可回源/可重建的产物，删了要重跑一次全量 OCR。</li>
 * </ul>
 *
 * <p>"按年龄"而不是"清空"是第三个必须钉住的点：正在跑的解析不能被误伤。
 */
class WorkDirJanitorTest {

    @TempDir
    Path tmp;

    private static Path file(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
        return path;
    }

    private static void age(Path path, Duration howOld) throws IOException {
        Files.setLastModifiedTime(path, FileTime.from(Instant.now().minus(howOld)));
    }

    private static AiSettings settingsAt(Path workDir) {
        AiSettings settings = new AiSettings();
        settings.setWorkDir(workDir);
        return settings;
    }

    @Test
    @DisplayName("只清超过 12 小时的中间产物：fresh 保留，docs/ 与 doc-meta.json 一个都不动")
    void sweepsOnlyStaleTransientFiles() throws IOException {
        Path work = tmp.resolve("work");
        Path staleTmp = file(work.resolve("tmp/upload-abc.pdf"), "stale-500mb");
        Path freshTmp = file(work.resolve("tmp/upload-def.pdf"), "in-flight");
        Path stalePage = file(work.resolve("pages/job-1/page-001.png"), "stale-1gb");
        Path freshPage = file(work.resolve("pages/job-2/page-001.png"), "in-flight");
        Path docJson = file(work.resolve("docs/doc-1.json"), "{\"docId\":\"doc-1\"}");
        Path chunks = file(work.resolve("chunks/doc-1.json"), "[]");
        Path meta = file(work.resolve("doc-meta.json"), "{}");

        age(staleTmp, Duration.ofDays(2));
        age(stalePage, Duration.ofDays(2));
        age(docJson, Duration.ofDays(30));   // 产物再旧也不能删
        age(chunks, Duration.ofDays(30));
        age(meta, Duration.ofDays(30));

        new WorkDirJanitor(settingsAt(work)).sweep();

        assertFalse(Files.exists(staleTmp), "超龄的上传暂存必须回收");
        assertFalse(Files.exists(stalePage), "超龄的页图必须回收（单份扫描件可达 GB 级）");
        assertTrue(Files.exists(freshTmp), "在途解析的文件不能被误伤");
        assertTrue(Files.exists(freshPage), "在途解析的文件不能被误伤");
        assertTrue(Files.exists(docJson), "docs/ 是可回源产物，不能在这里删");
        assertTrue(Files.exists(chunks));
        assertTrue(Files.exists(meta), "doc-meta.json 是检索元数据，删了要重解析才能找回");
    }

    @Test
    @DisplayName("幂等：连跑两次结果一致（启动清理不需要额外定时器）")
    void sweepIsIdempotent() throws IOException {
        Path work = tmp.resolve("work");
        Path stale = file(work.resolve("tmp/a.pdf"), "x");
        age(stale, Duration.ofDays(3));
        WorkDirJanitor janitor = new WorkDirJanitor(settingsAt(work));

        janitor.sweep();
        janitor.sweep();

        assertFalse(Files.exists(stale));
    }

    @Test
    @DisplayName("目录不存在 / workDir 未配置：静默跳过，绝不因清理失败拖住启动")
    void missingDirsAndNullWorkDirAreSafe() {
        Path work = tmp.resolve("empty-work");
        new WorkDirJanitor(settingsAt(work)).sweep();   // 一个目录都不存在
        new WorkDirJanitor(settingsAt(null)).sweep();   // 配置缺失

        assertFalse(Files.exists(work.resolve("tmp")), "清理不得顺手创建目录");
    }

    @Test
    @DisplayName("删不掉的文件只跳过（不让一个坏文件把整台 AI 服务挂着）")
    void undeletableEntriesAreSkipped() throws IOException {
        Path work = tmp.resolve("work");
        // 用"目录里还有新鲜文件"构造必然跳过：清理目标是文件，目录非空自然失败
        Path busyDir = work.resolve("tmp/busy");
        Path fresh = file(busyDir.resolve("still-writing.pdf"), "x");
        age(busyDir, Duration.ofDays(5));

        new WorkDirJanitor(settingsAt(work)).sweep();

        assertTrue(Files.exists(fresh), "非空目录里还有在跑的文件，跳过即可");
    }
}
