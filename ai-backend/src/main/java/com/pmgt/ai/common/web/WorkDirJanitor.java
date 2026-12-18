package com.pmgt.ai.common.web;

import com.pmgt.ai.common.config.AiSettings;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.stream.Stream;

/**
 * 启动时清理 {@code work/} 下的<b>遗留中间产物</b>（无状态化补漏，2026-11-05）。
 *
 * <h2>为什么需要它</h2>
 * {@code work/tmp/}（上传暂存）与 {@code work/pages/}（扫描件渲染出的页图）都是"请求期间用完即删"的
 * 中间物：正常路径由 {@code finally} 兜住，但 <b>进程被 kill / 容器被重建</b>时兜不住——
 * 一次 500MB 的附件解析被打断，就在共享盘上留 500MB 死文件；{@code pages/} 更狠，
 * 一个 300 页扫描件按 150 DPI 渲染能到 1GB 级。服务器无外网、磁盘是稀缺资源，
 * 这类"永不回收的残留"最终的表现是"磁盘满了 → 所有解析失败"，且报错指向不了真凶。
 *
 * <h2>为什么按"年龄"删而不是"清空"</h2>
 * ① 不误伤正在跑的解析：单份文件的处理以分钟计，{@link #MAX_AGE} 给到小时级，
 * 在跑的文件永远不会被碰（残留的才会）。
 * ② 启动清理是<b>幂等</b>的：频率无关、重复执行无副作用，不需要额外定时器（也就不会引入新的活体探针）。
 *
 * <p>只清这两个目录：{@code docs/}、{@code chunks/}、{@code vectors/}、{@code clean/}、
 * {@code doc-meta.json} 是<b>可回源/可重建的产物</b>，删了要靠重解析找回，不能在这里删。
 */
@Component
public class WorkDirJanitor {

    private static final Logger log = LoggerFactory.getLogger(WorkDirJanitor.class);

    /** 超过这个年龄的中间产物视为"上次没跑完的残留"。 */
    static final Duration MAX_AGE = Duration.ofHours(12);

    /** 只扫这两个目录（见类注释最后一段：其余目录不是"残留"，不能删）。 */
    private static final String[] TRANSIENT_DIRS = {"tmp", "pages"};

    private final AiSettings settings;

    public WorkDirJanitor(AiSettings settings) {
        this.settings = settings;
    }

    /**
     * 启动即扫一遍。
     *
     * <p>任何异常都只 WARN：清理是旁路，不能因为它让服务起不来
     * （宁可磁盘脏一点，也不能因为一个删不掉的旧文件把整台 AI 服务拖住）。
     */
    @PostConstruct
    public void sweep() {
        Path work = settings.getWorkDir();
        if (work == null) {
            return;
        }
        Instant deadline = Instant.now().minus(MAX_AGE);
        int files = 0;
        int dirs = 0;
        for (String name : TRANSIENT_DIRS) {
            Path dir = work.resolve(name);
            if (!Files.isDirectory(dir)) {
                continue;
            }
            try (Stream<Path> walk = Files.walk(dir)) {
                // 先删文件再删空目录：Files.walk 是深度优先，sorted(reverseOrder) 保证子项先于父项
                for (Path path : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    try {
                        if (Files.isDirectory(path)) {
                            // 目录删除只对"已经空了"的生效（非空会抛 DirectoryNotEmptyException），
                            // 于是"正在被写入的目录"天然不会被删——这正是我们要的保守行为
                            if (!path.equals(dir) && isStale(path, deadline)) {
                                Files.deleteIfExists(path);
                                dirs++;
                            }
                        } else if (isStale(path, deadline)) {
                            Files.deleteIfExists(path);
                            files++;
                        }
                    } catch (IOException e) {
                        log.debug("跳过一个清理目标 {}：{}", path, e.getMessage());
                    }
                }
            } catch (IOException e) {
                log.warn("清理 work/{} 失败（不影响启动）：{}", name, e.getMessage());
            }
        }
        if (files > 0 || dirs > 0) {
            log.info("已清理 work/ 下的遗留中间产物：{} 个文件、{} 个空目录（超过 {} 小时）",
                    files, dirs, MAX_AGE.toHours());
        }
    }

    private static boolean isStale(Path path, Instant deadline) {
        try {
            return Files.getLastModifiedTime(path).toInstant().isBefore(deadline);
        } catch (IOException e) {
            return false;
        }
    }
}
