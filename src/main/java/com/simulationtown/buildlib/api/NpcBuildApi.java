package com.simulationtown.buildlib.api;

import com.simulationtown.buildlib.npc.NpcBuildTask;
import com.simulationtown.buildlib.npc.NpcItemTransfer;
import com.simulationtown.NPC.NPC;
import com.simulationtown.building.BuildingData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;

import java.util.UUID;

/**
 * NPC 建造统一 API (SimulationTown GUI/事件从这里调用, 不用碰内部类).
 *
 * <h2>典型雇佣流程 (主模组雇佣确认回调里)</h2>
 * <pre>{@code
 * NPC npc = NPC_spawn.spawnNPC(level, 工地旁坐标);          // 或人口系统生成的 NPC
 * NpcBuildApi.handOver(player, npc, Items.OAK_PLANKS, 64);  // 玩家交料 (自动进 NPC 背包)
 * NpcBuildTask task = NpcBuildApi.startBuild(npc, building, level);
 * if (task == null) { /* 未绑定/解析失败, 给玩家提示 *\/ }
 * }</pre>
 *
 * <h2>拆除/解雇时</h2>
 <pre>{@code
 * NpcBuildApi.stopBuild(npc);
 * }</pre>
 *
 * <h2>UI 查询</h2>
 * <pre>{@code
 * double p = NpcBuildApi.progress(npc);       // 0~1, 喂完成度显示
 * boolean stuck = NpcBuildApi.isStuck(npc);   // true = 材料不足停工中
 * }</pre>
 *
 * <h2>规则</h2>
 * <ul>
 *   <li>建筑 nbt 里的 4 种分类管理方块 (住宅/工业/农业/特殊) 免扣料 — 建筑自带</li>
 *   <li>其余方块按 block→item 从 NPC 背包逐个扣, 不够自动停工, 补料自动恢复</li>
 *   <li>进度实时写回 BuildingData.setCompletion (UI 完成度直接绑它)</li>
 * </ul>
 */
public final class NpcBuildApi {

    private NpcBuildApi() {}

    /** 指派建造: NPC 走到工地, 逐块放置并从自己背包扣料. 返回任务 (null = 未绑定/解析失败) */
    public static NpcBuildTask startBuild(NPC npc, BuildingData building, ServerLevel level) {
        return NpcBuildTask.assign(npc, building, level);
    }

    /**
     * 带绑定玩家的指派 (雇佣流程用): 建造中途材料不足时, 聊天栏提示 owner 去补料 —
     * 每轮停工只提示一次, 补到料复工后再停工才会再提示; owner 离线时上线后补发.
     *
     * @param ownerUuid 雇佣时的操作玩家 (缺料提示收件人), 可为 null (不提示)
     */
    public static NpcBuildTask startBuild(NPC npc, BuildingData building, ServerLevel level, UUID ownerUuid) {
        return NpcBuildTask.assign(npc, building, level, 0, ownerUuid);
    }

    /** 取消建造任务 (解雇 NPC / 拆除建筑时调用, 无任务则静默) */
    public static void stopBuild(NPC npc) {
        NpcBuildTask.cancel(npc.getStringUUID());
    }

    /** 是否处于"材料不足"停工状态 */
    public static boolean isStuck(NPC npc) {
        NpcBuildTask task = NpcBuildTask.get(npc.getStringUUID());
        return task != null && task.isStuck();
    }

    /** 正在建造的建筑身份字符串 (如 "residence/house_a"), 没有进行中任务返回 null (UI 显示用) */
    public static String buildingId(NPC npc) {
        NpcBuildTask task = NpcBuildTask.get(npc.getStringUUID());
        return task == null ? null : task.getBuildingId();
    }

    /** 建造进度 0~1, 没有进行中任务返回 -1 (与"已完成"的 1.0 区分开, UI 判断用) */
    public static double progress(NPC npc) {
        NpcBuildTask task = NpcBuildTask.get(npc.getStringUUID());
        return task == null ? -1.0 : task.progress();
    }

    /** 当前停工缺的材料 (没停工/没任务返回 null, UI 显示用) */
    public static Item missingItem(NPC npc) {
        NpcBuildTask task = NpcBuildTask.get(npc.getStringUUID());
        return task == null ? null : task.getMissingItem();
    }

    /** 玩家把材料交给 NPC (最多 amount 个, 自动堆叠进 NPC 背包), 返回实际转移数 */
    public static int handOver(ServerPlayer player, NPC npc, Item item, int amount) {
        return NpcItemTransfer.takeFromPlayer(player, npc, item, amount);
    }

    /**
     * 读取建筑伴生 json (与建筑 nbt 同目录同名, 如 "agriculture/养鸡场.json").
     * 按 {@link com.simulationtown.building.BuildData#getPackPath()} 分流:
     * 有建筑包 → 从 zip 内读条目; 无 → 旧散装文件.
     * 没有伴生 json / 读取出错返回 null, 调用方走默认值.
     */
    private static com.google.gson.JsonObject configFor(String buildingId) {
        if (buildingId == null || buildingId.isEmpty()) return null;
        int slash = buildingId.indexOf('/');
        if (slash <= 0 || slash == buildingId.length() - 1) return null;
        String cat = buildingId.substring(0, slash);
        String name = buildingId.substring(slash + 1);
        try {
            String packPath = com.simulationtown.building.BuildPackManager.currentPack();
            if (packPath != null && !packPath.isBlank()) {
                java.nio.file.Path zip = com.buildlib.structure.BuildingScanner.resolvePackPath(packPath);
                String text = zip == null ? null
                        : com.buildlib.structure.BuildingScanner.readPackCompanion(zip, cat, name, ".json");
                if (text != null) {
                    return com.google.gson.JsonParser.parseString(text).getAsJsonObject();
                }
                // 当前包没有 → 扫描所有包兜底 (跨包建筑: 建了包A的建筑后切到包B, 仍可雇佣/读配置)
                for (String pack : com.simulationtown.building.BuildPackManager.listPacks()) {
                    if (pack.equals(packPath)) continue;
                    java.nio.file.Path other = com.buildlib.structure.BuildingScanner.resolvePackPath(pack);
                    if (other == null) continue;
                    String t = com.buildlib.structure.BuildingScanner.readPackCompanion(other, cat, name, ".json");
                    if (t != null) {
                        return com.google.gson.JsonParser.parseString(t).getAsJsonObject();
                    }
                }
            }
            java.nio.file.Path json = com.buildlib.structure.BuildingScanner.companionFile(
                    new com.buildlib.structure.BuildingInfo(cat, name), ".json");
            if (json == null || !java.nio.file.Files.exists(json)) return null;
            return com.google.gson.JsonParser.parseString(
                    java.nio.file.Files.readString(json)).getAsJsonObject();
        } catch (Exception e) {
            com.buildlib.BuildLib.LOGGER.warn("[NPC任务] 读取建筑配置失败: {}", buildingId, e);
            return null;
        }
    }

    /**
     * 建筑的职业要求 (雇佣时把 NPC 设置为该职业).
     * json 字段: {@code {"job": "Chicken_farmer"}}; 没有该字段返回 null (保持 NPC 原职业).
     */
    public static String jobFor(String buildingId) {
        com.google.gson.JsonObject obj = configFor(buildingId);
        return obj != null && obj.has("job") && !obj.get("job").getAsString().isBlank()
                ? obj.get("job").getAsString().trim() : null;
    }

    /**
     * 建造该建筑需要的玩家资金 (建造时从玩家 PLAYER_JINGJI 扣, 资金 double 支持小数).
     * json 字段: {@code {"cost": 50}}; 没有该字段 = 0 (免费).
     */
    public static double costFor(String buildingId) {
        com.google.gson.JsonObject obj = configFor(buildingId);
        return obj != null && obj.has("cost") ? obj.get("cost").getAsDouble() : 0.0;
    }

    /**
     * 建筑类型 (如 {@code restaurant}), 用于按类型区分建筑而不是文件名.
     * json 字段: {@code {"building_type": "restaurant"}}; 没有该字段返回 null.
     */
    public static String buildingTypeFor(String buildingId) {
        com.google.gson.JsonObject obj = configFor(buildingId);
        return obj != null && obj.has("building_type") && !obj.get("building_type").getAsString().isBlank()
                ? obj.get("building_type").getAsString().trim() : null;
    }

    /**
     * 未开工建筑的全量材料清单 (蓝图统计): 免扣材料/管理方块不计, 可互换类按类聚合, 数量降序.
     * 按当前包解析; 当前包没有该建筑时跨包兜底 (和 {@link #configFor} 同口径), 最后试旧散装文件.
     * 解析失败返回空列表.
     */
    public static java.util.List<MaterialNeed> blueprintMaterials(String buildingId) {
        if (buildingId == null || buildingId.isEmpty()) return java.util.List.of();
        String packPath = com.simulationtown.building.BuildPackManager.currentPack();
        java.util.List<MaterialNeed> r = com.simulationtown.buildlib.npc.NpcBuildTask
                .fullMaterialBill(buildingId, packPath);
        if (!r.isEmpty()) return r;
        if (packPath != null && !packPath.isBlank()) {
            for (String pack : com.simulationtown.building.BuildPackManager.listPacks()) {
                if (pack.equals(packPath)) continue;
                r = com.simulationtown.buildlib.npc.NpcBuildTask.fullMaterialBill(buildingId, pack);
                if (!r.isEmpty()) return r;
            }
        }
        return com.simulationtown.buildlib.npc.NpcBuildTask.fullMaterialBill(buildingId, null);
    }

    /**
     * 商店商品 (SHOPER 职业 NPC 的货架). 建筑伴生 json 的 goods 数组, 买一份收一个价:
     * <pre>{@code "goods": [ {"item": "minecraft:cod", "count": 3, "price": 0.4} ]}</pre>
     * count 缺省 1, price 缺省 0 (免费), item 无效则跳过并记日志; goods 缺失返回空列表.
     */
    public static java.util.List<ShopGood> goodsFor(String buildingId) {
        java.util.List<ShopGood> out = new java.util.ArrayList<>();
        com.google.gson.JsonObject obj = configFor(buildingId);
        if (obj == null || !obj.has("goods") || !obj.get("goods").isJsonArray()) return out;
        for (com.google.gson.JsonElement el : obj.getAsJsonArray("goods")) {
            if (!el.isJsonObject()) continue;
            com.google.gson.JsonObject g = el.getAsJsonObject();
            String itemId = g.has("item") ? g.get("item").getAsString() : "";
            Item item = itemId.isEmpty() ? null
                    : net.minecraft.core.registries.BuiltInRegistries.ITEM
                        .getOptional(net.minecraft.resources.ResourceLocation.tryParse(itemId)).orElse(null);
            if (item == null) {
                if (!itemId.isEmpty()) {
                    com.buildlib.BuildLib.LOGGER.warn("[商店] 商品 id 无效: {} ({})", itemId, buildingId);
                }
                continue;
            }
            int count = Math.max(1, g.has("count") ? g.get("count").getAsInt() : 1);
            double price = Math.max(0.0, g.has("price") ? g.get("price").getAsDouble() : 0.0);
            out.add(new ShopGood(new net.minecraft.world.item.ItemStack(item, count), price));
        }
        return out;
    }

    /** 一份商品 = 一组物品 + 一个总价 (按份卖, 买一次给整组; 价格 double 支持小数) */
    public record ShopGood(net.minecraft.world.item.ItemStack stack, double price) {}

    /**
     * 一条材料需求: 物品 + 还差多少个.
     * group 非空 = 可互换类需求 (如 "木板"): 图标只是代表物品, 交任意同类变体都行.
     */
    public record MaterialNeed(net.minecraft.world.item.Item item, int count, String group) {}

    /**
     * 这个 NPC 剩下还需要什么材料 (从当前进度到完工, 管理方块和免扣材料已过滤,
     * 口径和实际扣料一致, 可互换类按类聚合). 数量降序. 没有进行中建造任务返回空列表.
     */
    public static java.util.List<MaterialNeed> remainingMaterials(NPC npc) {
        NpcBuildTask task = NpcBuildTask.get(npc.getStringUUID());
        return task == null ? java.util.List.of() : task.remainingMaterials();
    }

    /** 停工缺料可读名 (可互换类显示 "木板"; 没停工返回 null) */
    public static String missingLabel(NPC npc) {
        NpcBuildTask task = NpcBuildTask.get(npc.getStringUUID());
        return task == null ? null : task.getMissingLabel();
    }
}
