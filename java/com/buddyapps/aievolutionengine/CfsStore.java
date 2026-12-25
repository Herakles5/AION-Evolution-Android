package com.buddyapps.aievolutionengine;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Pure-Java storage of the engine state inside a CosmOS Crystal File System
 * (CFS v1) image, so the learned state takes less space than plain JSON.
 *
 * Layout (512-byte sectors, little endian, same field formats as the desktop
 * cosmos_cfs_engine.py, only packed tighter so small states stay small):
 *   LBA 0: boot/header (zeros)
 *   LBA 1: superblock ("CFS1", version, geometry, volume label)
 *   LBA 2: allocation bitmap (1 bit per 4 KiB cluster)
 *   LBA 3: root directory (64-byte entries, entry 0 = Soul Record "aion-state")
 *   LBA 4+: data clusters (8 sectors each), holding the gzip-compressed state
 *
 * The payload is gzip-compressed before it is written into the data clusters.
 * No Android classes are used here, so the roundtrip can be tested on a JVM.
 */
public final class CfsStore {
    private static final int SECTOR_SIZE = 512;
    private static final int SECTORS_PER_CLUSTER = 8; // 4 KiB clusters
    private static final int CLUSTER_SIZE = SECTOR_SIZE * SECTORS_PER_CLUSTER;

    private static final int SUPERBLOCK_LBA = 1;
    private static final int BITMAP_LBA = 2;
    private static final int ROOT_DIR_LBA = 3;
    private static final int DATA_START_LBA = 4;

    private static final int CFS_MAGIC = 0x43465331; // "CFS1"
    private static final int CFS_VERSION = 1;

    private static final int ENTRY_TYPE_SOUL = 3;
    private static final int FLAG_AION_SOUL = 0x04;

    private static final String VOLUME_NAME = "AIONSTATE";
    private static final String SOUL_NAME = "aion-state";

    private CfsStore() {
    }

    /** Writes json as a CFS image with one Soul Record, atomically. */
    public static void writeState(File target, byte[] json) throws IOException {
        byte[] data = gzip(json);
        int clusters = Math.max(1, (data.length + CLUSTER_SIZE - 1) / CLUSTER_SIZE);
        long totalSectors = DATA_START_LBA + (long) clusters * SECTORS_PER_CLUSTER;

        File tmp = new File(target.getAbsolutePath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            writeSector(out, new byte[SECTOR_SIZE]); // LBA 0: boot/header
            writeSector(out, superblock(totalSectors));
            writeSector(out, bitmap(clusters));
            writeSector(out, rootDirectory(data.length));
            out.write(data);
            int padded = clusters * CLUSTER_SIZE;
            byte[] zeros = new byte[Math.min(CLUSTER_SIZE, 4096)];
            int remaining = padded - data.length;
            while (remaining > 0) {
                int chunk = Math.min(remaining, zeros.length);
                out.write(zeros, 0, chunk);
                remaining -= chunk;
            }
        }
        if (target.exists() && !target.delete()) {
            // Fall through: rename usually replaces the old file on Android anyway.
        }
        if (!tmp.renameTo(target)) {
            try (InputStream in = new FileInputStream(tmp);
                 FileOutputStream out = new FileOutputStream(target)) {
                copy(in, out);
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    /**
     * Reads the Soul Record back and decompresses it.
     * Returns null when the image is missing or invalid.
     */
    public static byte[] readState(File image) {
        if (image == null || !image.isFile()) {
            return null;
        }
        try {
            byte[] all = readAll(image);
            if (all.length < DATA_START_LBA * SECTOR_SIZE) {
                return null;
            }
            ByteBuffer buf = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN);
            if (buf.getInt(SUPERBLOCK_LBA * SECTOR_SIZE) != CFS_MAGIC) {
                return null;
            }
            // root directory entry 0
            int rootOffset = ROOT_DIR_LBA * SECTOR_SIZE;
            int type = buf.get(rootOffset) & 0xFF;
            if (type != ENTRY_TYPE_SOUL && type != 1 && type != 4) {
                return null;
            }
            long startLba = buf.getLong(rootOffset + 48); // type(1) + flags(1) + filename(46)
            long fileSize = buf.getLong(rootOffset + 56);
            long offset = startLba * SECTOR_SIZE;
            if (fileSize <= 0 || offset < 0 || offset + fileSize > all.length) {
                return null;
            }
            byte[] payload = new byte[(int) fileSize];
            System.arraycopy(all, (int) offset, payload, 0, payload.length);
            return ungzip(payload);
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] superblock(long totalSectors) {
        ByteBuffer buf = ByteBuffer.allocate(SECTOR_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(CFS_MAGIC);
        buf.putInt(CFS_VERSION);
        buf.putInt(SECTOR_SIZE);
        buf.putInt(SECTORS_PER_CLUSTER);
        buf.putLong(totalSectors);
        buf.putLong(BITMAP_LBA);
        buf.putLong(ROOT_DIR_LBA);
        buf.putLong(DATA_START_LBA);
        byte[] name = new byte[32];
        byte[] label = VOLUME_NAME.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(label, 0, name, 0, label.length);
        buf.put(name);
        // remaining 432 bytes stay zero (reserved)
        return buf.array();
    }

    private static byte[] bitmap(int clusters) {
        byte[] map = new byte[SECTOR_SIZE];
        for (int i = 0; i < clusters; i++) {
            map[i / 8] |= (byte) (1 << (i % 8));
        }
        return map;
    }

    private static byte[] rootDirectory(long fileSize) {
        ByteBuffer buf = ByteBuffer.allocate(SECTOR_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        buf.put((byte) ENTRY_TYPE_SOUL);
        buf.put((byte) FLAG_AION_SOUL);
        byte[] name = new byte[46];
        byte[] label = SOUL_NAME.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(label, 0, name, 0, label.length);
        buf.put(name);
        buf.putLong(DATA_START_LBA);
        buf.putLong(fileSize);
        return buf.array();
    }

    private static void writeSector(FileOutputStream out, byte[] sector) throws IOException {
        out.write(sector, 0, SECTOR_SIZE);
    }

    private static byte[] gzip(byte[] json) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(bos)) {
            gz.write(json);
        }
        return bos.toByteArray();
    }

    private static byte[] ungzip(byte[] payload) throws IOException {
        try (GZIPInputStream gz = new GZIPInputStream(new ByteArrayInputStream(payload));
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            copy(gz, bos);
            return bos.toByteArray();
        } catch (IOException notGzipped) {
            return payload; // tolerate uncompressed payloads
        }
    }

    private static byte[] readAll(File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            copy(in, bos);
            return bos.toByteArray();
        }
    }

    private static void copy(InputStream in, java.io.OutputStream out) throws IOException {
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
    }
}
