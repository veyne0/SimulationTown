package com.simulationtown.building;

import com.buildlib.structure.BuildingScanner;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 当前建筑包 (zip) 的全局选择.
 *
 * <p>建筑文件夹 (simulation_town_buliding) 只放建筑包 zip; 建造方块 UI 里
 * 「选择建筑包」切换, 选中的包对全镇生效 (所有管理方块的建造任务都用它).</p>
 *
 * <p>当前包路径持久化在 {@code simulation_town_buliding/_current_pack.txt}
 * (下划线开头, 不会被当建筑包扫描). 读文件 + 内存缓存, 每次读盘开销可忽略.</p>
 */
public final class BuildPackManager {

    /** 当前包文件名 (根目录下的 zip 文件名, 不含路径); null/空 = 未选择. */
    private static String current = null;
    private static boolean loaded = false;

    private BuildPackManager() {}

    /** 记忆文件: 根目录/_current_pack.txt */
    private static Path storePath() {
        return net.neoforged.fml.loading.FMLPaths.GAMEDIR.get()
            .resolve(com.buildlib.structure.BuildingScanner.DEFAULT_ROOT_DIR)
            .resolve("_current_pack.txt");
    }

    /** 当前选中的建筑包 zip 文件名; 未选择返回 null. */
    public static String currentPack() {
        if (!loaded) {
            loaded = true;
            try {
                Path p = storePath();
                if (Files.exists(p)) {
                    String s = Files.readString(p, StandardCharsets.UTF_8).trim();
                    current = s.isEmpty() ? null : s;
                }
            } catch (Exception e) {
                current = null;
            }
        }
        return current;
    }

    /** 切换建筑包 (传 null/空 = 清除选择). 立即写盘. */
    public static void setPack(String packFileName) {
        current = (packFileName == null || packFileName.isBlank()) ? null : packFileName.trim();
        loaded = true;
        try {
            Path p = storePath();
            Files.createDirectories(p.getParent());
            if (current == null) {
                Files.deleteIfExists(p);
            } else {
                Files.writeString(p, current, StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            com.buildlib.BuildLib.LOGGER.warn("[建筑包] 保存当前包失败: {}", e.toString());
        }
    }

    /** 当前包的绝对路径; 未选择/文件已删除返回 null. */
    public static Path currentPackPath() {
        String c = currentPack();
        return c == null ? null : BuildingScanner.resolvePackPath(c);
    }

    /** 根目录下可选的建筑包列表 (zip 文件名). */
    public static List<String> listPacks() {
        return BuildingScanner.listPacks();
    }

    // ---------------- 包元数据 (包内与 zip 同名的 .json / .png) ----------------

    /** 包展示信息: name = zip 文件名去掉 .zip; icon = 包图标 png 字节 (没有为 null). */
    public record PackMeta(String name, String author, String description, byte[] icon) {}

    /** 图标字节缓存 (packName → png bytes), 重开界面/重启游戏刷新. */
    private static final java.util.Map<String, PackMeta> META_CACHE = new java.util.HashMap<>();

    /** 读包的展示信息 (作者/描述来自包内同名 json 的 "作者"/"描述" 字段, 兼容英文 author/description). */
    public static PackMeta packMeta(String packFileName) {
        if (packFileName == null || packFileName.isBlank()) return null;
        PackMeta cached = META_CACHE.get(packFileName);
        if (cached != null) return cached;
        Path zip = BuildingScanner.resolvePackPath(packFileName);
        if (zip == null) return null;
        String base = packFileName.endsWith(".zip")
                ? packFileName.substring(0, packFileName.length() - 4) : packFileName;
        String author = null;
        String desc = null;
        byte[] icon = null;
        try (java.util.zip.ZipFile zf = openZip(zip.toFile())) {
            java.util.zip.ZipEntry json = zf.getEntry(base + ".json");
            if (json != null) {
                try (java.io.InputStream in = zf.getInputStream(json)) {
                    com.google.gson.JsonObject o = com.google.gson.JsonParser
                        .parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8))
                        .getAsJsonObject();
                    author = o.has("作者") ? o.get("作者").getAsString()
                            : o.has("author") ? o.get("author").getAsString() : null;
                    desc = o.has("描述") ? o.get("描述").getAsString()
                            : o.has("description") ? o.get("description").getAsString() : null;
                }
            }
            java.util.zip.ZipEntry png = zf.getEntry(base + ".png");
            if (png == null || png.getSize() == 0) png = zf.getEntry(base + ".jpg");   // jpg 也能读 (STB 解码)
            if (png != null && png.getSize() > 0) {
                try (java.io.InputStream in = zf.getInputStream(png)) {
                    icon = in.readAllBytes();
                }
            }
        } catch (Exception e) {
            // 坏包不阻断界面, 走占位
        }
        PackMeta meta = new PackMeta(base, author == null ? "未知" : author, desc == null ? "" : desc, icon);
        META_CACHE.put(packFileName, meta);
        return meta;
    }

    /** 打开 zip: UTF-8 优先, 文件名解出乱码时按 GBK 重开 (Windows 右键压缩的包). */
    private static java.util.zip.ZipFile openZip(java.io.File file) throws java.io.IOException {
        java.util.zip.ZipFile utf8 =
                new java.util.zip.ZipFile(file, java.nio.charset.StandardCharsets.UTF_8);
        for (java.util.zip.ZipEntry e : utf8.stream().toArray(java.util.zip.ZipEntry[]::new)) {
            if (e.getName().indexOf('\uFFFD') >= 0) {
                utf8.close();
                return new java.util.zip.ZipFile(file, java.nio.charset.Charset.forName("GBK"));
            }
        }
        return utf8;
    }
}
