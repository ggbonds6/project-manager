package com.pmgt.common.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.FileNotFoundException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@link LocalAttachmentStorage}「附件文件不存在」时的行为。
 *
 * <p>本次改动（可诊断性）的红线是<b>用户可见行为不变</b>：仍然抛 {@link FileNotFoundException}
 * （Controller 据此返回 404「附件文件缺失」），只是额外打一条带<b>绝对路径</b>与
 * UPLOAD_DIR / UPLOAD_VOLUME 提示的 WARN。这里把这条契约钉住——
 * 顺带让构建输出里能看到真实打出来的日志行。
 */
class LocalAttachmentStorageTest {

    @Test
    void 文件不存在时仍抛FileNotFoundException且异常消息仍是file_path(@TempDir Path dir) {
        LocalAttachmentStorage storage = new LocalAttachmentStorage(dir.toString());

        FileNotFoundException e = assertThrows(FileNotFoundException.class,
                () -> storage.open("2026/09/不存在.pdf"));

        // 异常消息仍是 file_path：控制器只把异常类型换成 404 文案，用户可见行为没变
        assertEquals("2026/09/不存在.pdf", e.getMessage());
    }

    @Test
    void 删除存在的文件返回true且文件真的消失(@TempDir Path dir) throws Exception {
        LocalAttachmentStorage storage = new LocalAttachmentStorage(dir.toString());
        storage.save("2026/11/合同.pdf", new java.io.ByteArrayInputStream("内容".getBytes()), 6);

        boolean removed = storage.delete("2026/11/合同.pdf");

        org.junit.jupiter.api.Assertions.assertTrue(removed);
        org.junit.jupiter.api.Assertions.assertThrows(FileNotFoundException.class,
                () -> storage.open("2026/11/合同.pdf"));
    }

    @Test
    void 删除不存在的文件返回false不报错(@TempDir Path dir) {
        LocalAttachmentStorage storage = new LocalAttachmentStorage(dir.toString());

        boolean removed = storage.delete("2026/11/不存在.pdf");

        org.junit.jupiter.api.Assertions.assertFalse(removed);
    }

    @Test
    void 删除路径穿越仍被拒绝(@TempDir Path dir) {
        LocalAttachmentStorage storage = new LocalAttachmentStorage(dir.toString());

        assertThrows(IllegalArgumentException.class, () -> storage.delete("../../etc/passwd"));
    }
}
