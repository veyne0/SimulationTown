package com.simulationtown.buildlib.population;

import com.buildlib.BuildLib;
import com.simulationtown.NPC.NPC;
import com.simulationtown.NPC.NPC_spawn;
import com.simulationtown.SimulationTown;
import com.simulationtown.towncenter.centerBlockEntity;
import com.simulationtown.towncenter.centerblock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 人口管理系统 (SimulationTown 专属, 编译期直接引用其 NPC 与镇中心类).
 *
 * <h2>规则 (SimulationTown 定义)</h2>
 * <ul>
 *   <li>创建小镇 (镇中心方块被放置) → 默认生成 {@link #initialNpcCount()} 个 NPC, 出生点 = 镇中心坐标</li>
 *   <li>住宅建筑建造完成 → 镇中心 {@code add_resident_building_count()}
 *       (由主程序 listen_event 监听 BuildingFinishedEvent 完成 — NPC 真正盖完才计数);
 *       同时本类把无家 NPC 自动分配进新房 (NPC_home + 住宅 resident_name 登记)</li>
 *   <li>每日跨天检查一次: 目标人口 = min(住宅建筑数, 当前等级容量, 全镇人口上限);
 *       NPC 数不足目标 → 每天只补 1 个 (无论缺口多大), 直到补够</li>
 * </ul>
 *
 * <h2>计数来源 (全部复用主模组 centerBlockEntity 的现有字段)</h2>
 * <ul>
 *   <li>NPC 数 = {@code NPC_count} (spawn 后由 {@code add_NPC_count} 累加)</li>
 *   <li>住宅数 = {@code resident_building_count} (住宅建成事件累加)</li>
 *   <li>容量 = min({@code max_resident} 全镇上限, 等级容量 {@code now_max_resident});
 *       未升级 (0) 时按 {@link #initialNpcCount()} 处理</li>
 * </ul>
 * 注意: NPC 死亡/被清除时主模组的 NPC_count 不会自动减少, 数值对账是主模组后续的职责.
 *
 * <h2>持久化</h2>
 * 已初始化过的镇中心坐标集合存 SavedData ("buildlib_population"), 防止重复发 2 个初始 NPC
 * (镇中心被拆掉重放、服务器重启都不会再触发). 每日检查的镇中心集合 = 已初始化 ∪ GDP 注册表里
 * 出现过的中心.
 */
@EventBusSubscriber(modid = "simulation_town")
public final class PopulationManager {

    /** 初始 NPC 数 = 主程序 centerBlockEntity.init_resident (镇主可运行时调整) */
    private static int initialNpcCount() {
        return centerBlockEntity.init_resident;
    }

    /** 全镇人口上限 = 主程序 centerBlockEntity.max_resident */
    private static int hardCap() {
        return centerBlockEntity.max_resident;
    }

    private static final String DATA_NAME = "buildlib_population";
    private static final String LOG_TAG = "[人口] ";

    private PopulationManager() {}

    /** 已初始化过的镇中心 (SavedData 持久化) */
    static final class PopData extends SavedData {
        /** 初始 NPC 已发过的镇中心 (防重复发) */
        final Set<Long> initializedCenters = new HashSet<>();
        /** 已命名的镇中心 (名字门槛: 未命名的镇不生成 NPC) */
        final Set<Long> namedCenters = new HashSet<>();

        static PopData load(CompoundTag tag, HolderLookup.Provider registries) {
            PopData data = new PopData();
            ListTag list = tag.getList("initialized", Tag.TAG_LONG);
            for (int i = 0; i < list.size(); i++) {
                data.initializedCenters.add(((net.minecraft.nbt.LongTag) list.get(i)).getAsLong());
            }
            ListTag named = tag.getList("named", Tag.TAG_LONG);
            for (int i = 0; i < named.size(); i++) {
                data.namedCenters.add(((net.minecraft.nbt.LongTag) named.get(i)).getAsLong());
            }
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag list = new ListTag();
            for (Long p : initializedCenters) {
                list.add(net.minecraft.nbt.LongTag.valueOf(p));
            }
            tag.put("initialized", list);
            ListTag named = new ListTag();
            for (Long p : namedCenters) {
                named.add(net.minecraft.nbt.LongTag.valueOf(p));
            }
            tag.put("named", named);
            return tag;
        }
    }

    private static PopData data(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(PopData::new, PopData::load, null), DATA_NAME);
    }

    // ==================== 小镇创建: 默认发 2 个 NPC ====================

    /**
     * 镇中心方块被放置 = 创建小镇. 生成 {@link #initialNpcCount()} 个 NPC 并累加计数.
     * 同一位置只触发一次 (持久化去重), 拆掉重放/重启都不会重复发.
     */
    @SubscribeEvent
    public static void onCenterPlaced(BlockEvent.EntityPlaceEvent e) {
        if (!(e.getLevel() instanceof ServerLevel level) || level.isClientSide()) return;
        if (!(e.getPlacedBlock().getBlock() instanceof centerblock)) return;

        BlockPos center = e.getPos();
        PopData data = data(level);
        long key = center.asLong();
        if (data.initializedCenters.contains(key)) return;   // 拆掉重放不重复发

        // 名字门槛: 放镇中心的玩家没给小镇命名 → 不生成初始 NPC, 也不标记
        // (不标记 = 玩家以后命名调 markTownInitialized 时还能正常发初始 NPC)
        // 1.21.1 EntityPlaceEvent 只有 getEntity(), 非玩家放置 (活塞等) 直接跳过
        if (!(e.getEntity() instanceof net.minecraft.server.level.ServerPlayer placer)) return;
        String townName = placer.getData(SimulationTown.TOWN_CENTER_NAME.get());
        if (townName == null || townName.isBlank()) {
            BuildLib.LOGGER.info("{}小镇创建 ({}) 但未命名, 暂不生成初始 NPC (命名后自动补发)",
                LOG_TAG, center.toShortString());
            return;
        }

        data.namedCenters.add(key);
        data.initializedCenters.add(key);
        data.setDirty();
        spawnNpcs(level, center, initialNpcCount(), placer);
        BuildLib.LOGGER.info("{}小镇 \"{}\" 创建 ({}), 默认生成 {} 个 NPC",
            LOG_TAG, townName, center.toShortString(), initialNpcCount());
    }

    /**
     * 外部手动初始化 (命名入口): 小镇命名确认时由主模组调用.
     * 名字门槛解除: 首次调用会补发 {@link #initialNpcCount()} 个初始 NPC; 已初始化过则只记名字.
     */
    public static void markTownInitialized(ServerLevel level, BlockPos center) {
        PopData data = data(level);
        long key = center.asLong();
        data.namedCenters.add(key);
        if (data.initializedCenters.contains(key)) {
            data.setDirty();
            return;   // 初始 NPC 已发过 (放置时就命名过的镇走这条路)
        }
        data.initializedCenters.add(key);
        data.setDirty();
        spawnNpcs(level, center, initialNpcCount(), null);
        BuildLib.LOGGER.info("{}小镇命名完成, 补发 {} 个初始 NPC ({})",
            LOG_TAG, initialNpcCount(), center.toShortString());
    }

    /**
     * 小镇是否已完成初始 NPC 发放 (命名门槛已解除且发过初始 NPC).
     * 主模组用它判断"首次命名": 领启动资金等一次性奖励只在该返回 false 时发.
     */
    public static boolean isInitialized(ServerLevel level, BlockPos center) {
        return data(level).initializedCenters.contains(center.asLong());
    }

    /**
     * 放弃小镇: 清掉该坐标的人口去重记录 (已初始化/已命名).
     * 不清的话, 同一位置重建小镇会被"拆掉重放不重复发"挡住 — 新镇没 NPC 也没启动资金.
     * 数据在维度 SavedData 里, 玩家 removeData 清不到, 放弃小镇时由 GUI 调这里.
     */
    public static void clearTown(ServerLevel level, BlockPos center) {
        PopData data = data(level);
        long key = center.asLong();
        boolean changed = data.initializedCenters.remove(key);
        changed |= data.namedCenters.remove(key);
        if (changed) data.setDirty();
        BuildLib.LOGGER.info("{}放弃小镇 {}: 人口记录已清除 (重建视为新镇)", LOG_TAG, center.toShortString());
    }

    // ==================== 住宅建成 → 自动分配给无家 NPC ====================

    /**
     * 住宅建筑建成 (buildingId 以 "residence/" 开头) → 从镇长 ALL_NPC 名单里找第一个
     * 无家可归的 NPC 搬进这栋新房: NPC_home = 住宅坐标, 住宅 resident_name = NPC 名字.
     * 一栋房只住 1 人 (resident_name 是单数), 多余的无家 NPC 等下一栋房.
     * 已有人住的房不动 (玩家手动分配过); 房主离线/没绑镇中心跳过 (拿不到镇中心).
     */
    @SubscribeEvent
    public static void onResidenceFinished(com.buildlib.api.BuildingFinishedEvent e) {
        String id = e.getBuildingId();
        if (id == null || !id.startsWith("residence/")) return;
        ServerLevel level = e.getLevel();
        if (!(level.getBlockEntity(e.getManagerPos()) instanceof com.simulationtown.residence.residence_block_entity house)) return;
        if (!house.get_resident_name().isEmpty()) return;   // 已有人住, 不动

        ServerPlayer owner = e.getOwnerPlayer();
        if (owner == null) {
            BuildLib.LOGGER.warn("{}住宅 \"{}\" 建成, 但房主离线, 跳过自动分配", LOG_TAG, id);
            return;
        }
        if (owner.getData(SimulationTown.TOWN_CENTER.get()) == null) return;   // 野建筑, 不归任何镇管

        NPC homeless = findHomelessNpc(level, owner);
        if (homeless == null) {
            BuildLib.LOGGER.info("{}住宅 \"{}\" 建成, 镇里没有无家 NPC, 留作空房", LOG_TAG, id);
            return;
        }

        homeless.NPC_home = house.getBlockPos().immutable();
        house.set_resident_name(homeless.getName().getString());
        house.setChanged();
        // 聊天栏播报: 谁住进了哪栋房 (只发镇长; 住宅名 = buildingId 斜杠后的部分)
        owner.sendSystemMessage(Component.literal(
            "§a[小镇] " + homeless.getName().getString() + " 住进了「" + shortBuildingId(id) + "」"));
        BuildLib.LOGGER.info("{}住宅 \"{}\" 建成, 自动分配给 {} (镇中心 {})",
            LOG_TAG, id, homeless.getName().getString(),
            owner.getData(SimulationTown.TOWN_CENTER.get()).toShortString());
    }

    /** "residence/house_a" → "house_a" (建筑显示名, 与主程序 GUI 的 shortName 同口径) */
    private static String shortBuildingId(String buildingId) {
        int slash = buildingId.indexOf('/');
        return slash < 0 ? buildingId : buildingId.substring(slash + 1);
    }

    /** 无家判定: 家坐标处不是住宅 — 覆盖三种情况: 没家 (null) / 暂住镇中心 (家被拆后的安置点) /
     *  家坐标失效 (住宅被拆但 go_home_goal 还没轮到清). */
    private static boolean isHomeless(NPC npc) {
        BlockPos home = npc.NPC_home;
        if (home == null) return true;
        return !(npc.level().getBlockEntity(home) instanceof com.simulationtown.residence.residence_block_entity);
    }

    /**
     * 从镇长 ALL_NPC 名单里找第一个无家 NPC (实体所在区块未加载的跳过, 等下一栋房).
     */
    private static NPC findHomelessNpc(ServerLevel level, ServerPlayer owner) {
        for (String name : centerBlockEntity.get_all_NPC_name(owner)) {
            java.util.UUID uuid = centerBlockEntity.get_all_NPC_uuid(owner, name);
            if (uuid == null) continue;
            if (level.getEntity(uuid) instanceof NPC npc && isHomeless(npc)) {
                return npc;
            }
        }
        return null;
    }

    // ==================== 每日检查: 按住宅数/容量每天补 1 个 NPC ====================
    // (住宅计数由主程序 listen_event 监听 BuildingFinishedEvent 完成, 这里只负责补人;
    //  旧版在 BuildCompletedEvent 里计数 — 委派模式下管理方块一落地就发, 房子没盖就 +1, 已删)

    /** 每日跨天时调用 (保证"每天一次"), 由本类自挂的跨天检测驱动 */
    public static void onNewDay(ServerLevel level) {
        PopData popData = data(level);
        Set<Long> centers = new HashSet<>(popData.initializedCenters);

        for (Long centerPos : centers) {
            BlockPos center = BlockPos.of(centerPos);
            if (!(level.getBlockEntity(center) instanceof centerBlockEntity be)) continue;   // 区块未加载/中心已拆 → 跳过
            if (!popData.namedCenters.contains(centerPos)) continue;                         // 名字门槛: 未命名的镇不补 NPC

            // 旧档回填: town_pos 是后加字段, 老居民为 null → 在线镇长在时按名单补齐 (吃饭/领地判定都依赖它)
            ServerPlayer backfillOwner = level.getServer().getPlayerList().getPlayer(be.getUUID());
            if (backfillOwner != null) {
                for (String name : centerBlockEntity.get_all_NPC_name(backfillOwner)) {
                    java.util.UUID uuid = centerBlockEntity.get_all_NPC_uuid(backfillOwner, name);
                    if (uuid != null && level.getEntity(uuid) instanceof NPC npc && npc.town_pos == null) {
                        npc.town_pos = center;
                        BuildLib.LOGGER.info("{}回填: NPC {} town_pos → {}", LOG_TAG, name, center.toShortString());
                    }
                }
            }

            // 容量 = 小镇等级容量 (旧档没存过按一级容量 5 兜底), 且不超过全镇人口上限
            int capacity = Math.min(hardCap(),
                be.now_max_resident > 0 ? be.now_max_resident : 5);
            int target = Math.min(be.resident_building_count, capacity);
            int current = be.NPC_count;

            if (current >= target) {
                // 不静默: 让"住宅多但容量小"的情况在日志里可见, 避免误判为系统没跑
                BuildLib.LOGGER.info("{}第{}日检查: 中心 {} 住宅={} 容量={} NPC={} → {}",
                    LOG_TAG, level.getDayTime() / 24000, center.toShortString(),
                    be.resident_building_count, capacity, current,
                    current > target ? "超容量 " + (current - target) + " 个(不减少)" : "无需补充");
                continue;
            }

            // 每天最多增加 1 人: 无论缺口多大, 一天只调用一次生成方法, 缺口留给后面几天
            spawnNpcs(level, center, 1, null);
            BuildLib.LOGGER.info("{}第{}日检查: 中心 {} 住宅={} 容量={} NPC={} → 补 1 人 (缺口 {})",
                LOG_TAG, level.getDayTime() / 24000, center.toShortString(),
                be.resident_building_count, capacity, current, target - current);
        }
    }

    // ==================== 每日跨天检测 (2026-11-26 从 GdpManager 移入) ====================

    /** 每维度"上次检查到的天数" (内存; 重启后视作"昨天已检查", 最多漏一次当天补充, 不会重复) */
    private static final java.util.Map<net.minecraft.resources.ResourceKey<Level>, Long> LAST_DAY =
        new java.util.concurrent.ConcurrentHashMap<>();

    /** 每 tick 检查跨天: 原先由 GdpManager 的结算钩子顺带调用, GDP 迁走后在这里自挂 */
    @SubscribeEvent
    public static void onLevelTick(net.neoforged.neoforge.event.tick.LevelTickEvent.Post e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        long day = level.getDayTime() / 24000;
        var dim = level.dimension();
        Long known = LAST_DAY.get(dim);
        LAST_DAY.put(dim, day);
        if (known == null) known = day - 1;   // 重启后不从第 0 天重放, 避免重复补充
        if (day > known) onNewDay(level);
    }

    /**
     * 生成 n 个 NPC 到镇中心 (中心方块自身占一格, 生成在其上方防窒息), 成功几个就累加几个计数.
     *
     * <p>NPC 生成时要把名字/UUID 登记进镇长身上的 ALL_NPC 名单 (spawnNPC 的 player 参数),
     * 所以这里先解析镇长: preferred 非空直接用 (放置时命名, 就是放方块的玩家);
     * 否则从镇中心 BE 绑定的镇长 UUID 找在线玩家 — 镇长离线则本次跳过不生成
     * (名单没地方登记, 硬生成会变成"孤儿 NPC"), 等他上线由每日检查/下次入口再补。</p>
     */
    private static void spawnNpcs(ServerLevel level, BlockPos center, int n, ServerPlayer preferred) {
        ServerPlayer owner = preferred;
        if (owner == null) {
            if (level.getBlockEntity(center) instanceof centerBlockEntity be && be.getUUID() != null) {
                owner = level.getServer().getPlayerList().getPlayer(be.getUUID());
            }
        }
        if (owner == null) {
            BuildLib.LOGGER.warn("{}要生成 NPC, 但镇长不在线 ({}), 本次跳过 — 上线后会由每日检查补发",
                LOG_TAG, center.toShortString());
            return;
        }

        BlockPos spawnPos = center.above();
        int ok = 0;
        List<String> names = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            NPC spawned = NPC_spawn.spawnNPC(level, spawnPos, owner);
            if (spawned != null) {
                spawned.town_pos = center.immutable();   // 刚来小镇就绑定镇中心 (归属/领地判定用)
                ok++;
                names.add(spawned.getName().getString());
            } else {
                BuildLib.LOGGER.error("{}生成 NPC 失败 ({}), {}/{} 个成功 (多为实体未注册, 检查主模组 NPC_register 是否挂到 modEventBus)",
                    LOG_TAG, spawnPos.toShortString(), ok, n);
                break;
            }
        }
        if (ok > 0 && level.getBlockEntity(center) instanceof centerBlockEntity be) {
            be.add_NPC_count(ok);
            be.setChanged();
        }
        // 聊天栏播报: "xxx来到了你的小镇" — 只发给镇长 (来人是你家的事, 别的玩家不用看)
        if (!names.isEmpty() && owner != null) {
            owner.sendSystemMessage(Component.literal(
                "§a[小镇] " + String.join("、", names) + " 来到了你的小镇"));
        }
    }
}
