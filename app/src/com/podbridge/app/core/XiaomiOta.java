package com.podbridge.app.core;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * Pure helpers for the device-driven JieLi RCSP OTA flow used by Xiaomi / Redmi / POCO
 * earbuds: 0xE1 file-flag offset -> 0xE2 eligibility -> 0xE3 enter update mode ->
 * device pulls blocks with 0xE8/0xE5 -> 0xE6 verify status -> 0xE7 reboot.
 *
 * <p>Protocol facts are from public JieLi RCSP documentation (OpenRCSP-SDK PROTOCOL.md
 * §16 and the official jl_bt_ota command definitions). The Xiaomi variants still need
 * real-hardware OTA verification; all writes are strictly user-confirmed and MD5-gated.
 * No Android dependencies.</p>
 */
public final class XiaomiOta {
    private XiaomiOta() {
    }

    public static final int OP_GET_FILE_OFFSET = 0xE1;
    public static final int OP_INQUIRE_UPDATE = 0xE2;
    public static final int OP_ENTER_UPDATE_MODE = 0xE3;
    public static final int OP_EXIT_UPDATE_MODE = 0xE4;
    public static final int OP_SEND_BLOCK = 0xE5;
    public static final int OP_QUERY_STATUS = 0xE6;
    public static final int OP_REBOOT = 0xE7;
    public static final int OP_CONTENT_SIZE = 0xE8;

    public static final int MAX_FIRMWARE_BYTES = 64 * 1024 * 1024;
    public static final int MAX_BLOCK_BYTES = 16 * 1024;
    public static final int MIN_BATTERY_PERCENT = 30;

    public static final class FileFlag {
        public final long offset;
        public final int length;

        FileFlag(long offset, int length) {
            this.offset = offset;
            this.length = length;
        }
    }

    public static final class BlockRequest {
        public final long offset;
        public final int length;

        BlockRequest(long offset, int length) {
            this.offset = offset;
            this.length = length;
        }
    }

    public static long u32be(byte[] b, int off) {
        if (b == null || off < 0 || off + 4 > b.length) return -1L;
        return ((long) (b[off] & 0xFF) << 24)
                | ((long) (b[off + 1] & 0xFF) << 16)
                | ((long) (b[off + 2] & 0xFF) << 8)
                | (long) (b[off + 3] & 0xFF);
    }

    public static int u16be(byte[] b, int off) {
        if (b == null || off < 0 || off + 2 > b.length) return -1;
        return ((b[off] & 0xFF) << 8) | (b[off + 1] & 0xFF);
    }

    /** Parse the 0xE1 response payload: u32 flag offset + u16 flag length. */
    public static FileFlag parseFileFlag(byte[] body) {
        if (body == null || body.length < 6) return null;
        long off = u32be(body, 0);
        int len = u16be(body, 4);
        if (off < 0 || off > MAX_FIRMWARE_BYTES || len < 0 || len > MAX_BLOCK_BYTES) return null;
        if (off + len > MAX_FIRMWARE_BYTES) return null;
        return new FileFlag(off, len);
    }

    /** Parse the 0xE5 block request payload: u32 offset + u16 length. */
    public static BlockRequest parseBlockRequest(byte[] body) {
        if (body == null || body.length < 6) return null;
        long off = u32be(body, 0);
        int len = u16be(body, 4);
        if (off < 0 || off > MAX_FIRMWARE_BYTES || len < 0 || len > MAX_BLOCK_BYTES) return null;
        if (off + len > MAX_FIRMWARE_BYTES) return null;
        return new BlockRequest(off, len);
    }

    /** Parse the 0xE8 content-size payload: u32 total [, u32 progress]. Returns -1 if invalid. */
    public static long parseContentSize(byte[] body) {
        if (body == null || body.length < 4) return -1L;
        long total = u32be(body, 0);
        if (total <= 0 || total > MAX_FIRMWARE_BYTES) return -1L;
        return total;
    }

    /** Human-readable reason for the 0xE2 can-update byte. */
    public static String canUpdateReason(int code) {
        switch (code) {
            case 0: return "可更新";
            case 1: return "耳机电量不足";
            case 2: return "升级文件校验失败";
            case 3: return "升级文件版本与当前相同";
            case 4: return "双耳未连接";
            case 5: return "耳机未在充电盒中";
            case 6: return "已有升级进行中";
            case 7: return "设备处于双连接状态";
            default: return "设备拒绝更新（代码 " + code + "）";
        }
    }

    /** Human-readable reason for the 0xE6 verification-status byte. */
    public static String statusReason(int code) {
        switch (code) {
            case 0: return "校验通过";
            case 1: return "设备接收数据校验失败";
            case 2: return "升级失败";
            case 3: return "升级密钥不匹配";
            case 4: return "升级文件校验失败";
            case 5: return "升级类型不匹配";
            case 6: return "升级数据长度错误";
            case 7: return "Flash 读写失败";
            case 8: return "升级命令超时";
            case 9: return "固件与当前版本相同";
            default: return "升级失败（代码 " + code + "）";
        }
    }

    /** Lower-case MD5 hex used for firmware package integrity checks. */
    public static String md5Hex(byte[] data) {
        if (data == null) return "";
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(data);
            StringBuilder sb = new StringBuilder(32);
            for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    public static String md5Hex(String text) {
        return md5Hex(text == null ? new byte[0] : text.getBytes(StandardCharsets.UTF_8));
    }
}
