package com.simulationtown.buildlib.npc;

import com.buildlib.BuildLib;
import com.simulationtown.NPC.NPC;
import com.simulationtown.building.BuildingData;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * NPC 建造任务持久化 (SavedData, 挂在主世界数据层).
 *
 * <h2>解决的问题</h2>
 * {@link NpcBuildTask} 的任务表在内存里, 服务器重启即丢 — NPC 建到一半的建筑永远停在那.
 * 本类把进行中的任务落盘, 重启后自动找回:
 * <ol>
 *   <li>{@code ServerStartedEvent}: 从 data/buildlib_npc_tasks.dat 读回待恢复列表</li>
 *   <li>{@code ServerTickEvent.Post}: 逐条尝试重联 — 维度加载 + NPC 实体在 +
 *       bindPos 处的管理方块 BE 存在且 buildingId 对得上 → 按 resumeIndex 重新 assign</li>
 *   <li>条件不满足就每 tick 重试; 超过 {@link #TIMEOUT_TICKS} (约 10 分钟) 丢弃并警告</li>
 * </ol>
 *
 * <h2>匹配键</h2>
 * bindPos (管理方块坐标 asLong) — 建筑唯一, 与 BuildingData.getBindPos() 对齐.
 * 旋转量不在这里存: 主模组已把 rotation_steps 编进 BE 存档, 重联时读 be.getRotationSteps().
 *
 * <h2>写盘时机</h2>
 * assign / 每 10 块推进 / 完成 / 取消 都会 setDirty, 随区块自动落盘.
 */
@EventBusSubscriber(modid = "simulation_town")
public final class NpcTaskStorage extends SavedData {

    private static final String DATA_NAME = "buildlib_npc_tasks";
    /** 重联尝试上限 (tick): 约 10 分钟仍找不齐 NPC/工地就丢弃 */
    private static final long TIMEOUT_TICKS = 12000L;

    /** 一条待恢复任务 (内存态; index 可变所以不用 record) */
    public static final class Pending {
        public final String dim;          // 维度 id, 如 "minecraft:overworld"
        public final UUID npcUuid;
        public final String buildingId;
        public final long bindPos;        // BlockPos.asLong()
        public final UUID ownerUuid;      // 缺料提示收件人 (可为 null)
        public int index;                 // 恢复起点 (已完成块数)
        long age;                         // 本次会话已等待的 tick 数

        Pending(String dim, UUID npcUuid, String buildingId, long bindPos, UUID ownerUuid, int index) {
            this.dim = dim;
            this.npcUuid = npcUuid;
            this.buildingId = buildingId;
            this.bindPos = bindPos;
            this.ownerUuid = ownerUuid;
            this.index = index;
        }
    }

    /** bindPos(asLong) → pending; 静态表, 单服务器一份数据没问题 */
    private static final Map<Long, Pending> PENDING = new ConcurrentHashMap<>();
    /** 当前 SavedData 实例 (setDirty 用, load/构造时刷新) */
    private static NpcTaskStorage instance;

    public NpcTaskStorage() {
        instance = this;
    }

    // ==================== 存取 ====================

    private static NpcTaskStorage get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(NpcTaskStorage::new, NpcTaskStorage::load, null), DATA_NAME);
    }

    private static NpcTaskStorage load(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        NpcTaskStorage s = new NpcTaskStorage();
        ListTag list = tag.getList("Tasks", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag c = list.getCompound(i);
            try {
                UUID owner = c.hasUUID("Owner") ? c.getUUID("Owner") : null;
                Pending p = new Pending(c.getString("Dim"), c.getUUID("Npc"), c.getString("Building"),
                    c.getLong("BindPos"), owner, c.getInt("Index"));
                PENDING.put(p.bindPos, p);
            } catch (Exception e) {
                BuildLib.LOGGER.warn("[NPC任务] 跳过损坏的持久化任务记录 #{}", i);
            }
        }
        if (!PENDING.isEmpty()) {
            BuildLib.LOGGER.info("[NPC任务] 从存档恢复 {} 条未完成任务, 等待维度/NPC 加载后重联", PENDING.size());
        }
        return s;
    }

    @Override
    public CompoundTag save(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Pending p : PENDING.values()) {
            CompoundTag c = new CompoundTag();
            c.putString("Dim", p.dim);
            c.putUUID("Npc", p.npcUuid);
            c.putString("Building", p.buildingId);
            c.putLong("BindPos", p.bindPos);
            if (p.ownerUuid != null) c.putUUID("Owner", p.ownerUuid);
            c.putInt("Index", p.index);
            list.add(c);
        }
        tag.put("Tasks", list);
        return tag;
    }

    // ==================== 写入 (NpcBuildTask 调用) ====================

    /** 指派任务时登记 (重复指派按 bindPos 覆盖; ownerUuid 可为 null) */
    static void record(ServerLevel level, UUID npcUuid, String buildingId, BlockPos bindPos,
                       int index, UUID ownerUuid) {
        PENDING.put(bindPos.asLong(), new Pending(
            level.dimension().location().toString(), npcUuid, buildingId,
            bindPos.asLong(), ownerUuid, index));
        // 不依赖 instance 非空: 直接从服务器拿/建 SavedData, 保证 setDirty 一定落到正确实例上
        NpcTaskStorage storage = get(level.getServer());
        storage.setDirty();
        BuildLib.LOGGER.info("[NPC任务] 登记待恢复任务: npc={} building={} index={} (共 {} 条)",
            npcUuid.toString().substring(0, 8), buildingId, index, PENDING.size());
    }

    /** 每放 10 块推进一次进度 */
    static void updateIndex(ServerLevel level, BlockPos bindPos, int index) {
        Pending p = PENDING.get(bindPos.asLong());
        if (p != null && p.index != index) {
            p.index = index;
            if (instance != null) instance.setDirty();
        }
    }

    /** 任务完成/取消时清除 */
    static void remove(BlockPos bindPos) {
        if (instance != null && PENDING.remove(bindPos.asLong()) != null) {
            instance.setDirty();
        }
    }

    // ==================== 重启恢复 ====================

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent e) {
        PENDING.clear();
        get(e.getServer());   // 有存档就 load 填表, 没有就空表
        BuildLib.LOGGER.info("[NPC任务] 启动恢复: {} 条待恢复任务", PENDING.size());
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post e) {
        if (PENDING.isEmpty()) return;
        MinecraftServer server = e.getServer();
        Iterator<Pending> it = PENDING.values().iterator();
        while (it.hasNext()) {
            Pending p = it.next();
            p.age++;
            if (p.age > TIMEOUT_TICKS) {
                BuildLib.LOGGER.warn("[NPC任务] 恢复超时, 丢弃任务 {} @ {} (NPC 或工地一直没加载)",
                    p.buildingId, BlockPos.of(p.bindPos).toShortString());
                it.remove();
                if (instance != null) instance.setDirty();
                continue;
            }
            ServerLevel level = findLevel(server, p.dim);
            if (level == null) continue;                                   // 维度还没加载
            if (!(level.getEntity(p.npcUuid) instanceof NPC npc)) continue; // NPC 还没进世界
            if (!(level.getBlockEntity(BlockPos.of(p.bindPos)) instanceof BuildingData be)) continue;
            if (!p.buildingId.equals(be.getBuildingId())) continue;         // 绑定变了 (被重建/拆除)

            // 内存里已有该 NPC 的活任务 = 正在建造中, 不重复 assign;
            // 也不能删记录 — record 是任务的持久化镜像, 与活任务并存是正常状态,
            // 任务完成/取消时 NpcBuildTask 会调 remove() 清掉它
            if (NpcBuildTask.get(p.npcUuid.toString()) != null) {
                continue;
            }

            NpcBuildTask.assign(npc, be, level, Math.max(0, p.index), p.ownerUuid);
            // 注意: assign 内部会调 record() 重新登记一条持久化镜像 (与活任务并存),
            // 这里不能再 it.remove() — 不然镜像刚建立就被删, 中途退出存档又是空的.
            // 记录的最终清除由任务完成/取消路径的 NpcTaskStorage.remove() 负责
            BuildLib.LOGGER.info("[NPC任务] 持久化任务已重联: NPC {} 继续 \"{}\" @ {}/{}",
                npc.getName().getString(), p.buildingId, p.index, p.buildingId);
        }
    }

    private static ServerLevel findLevel(MinecraftServer server, String dim) {
        for (ServerLevel l : server.getAllLevels()) {
            if (l.dimension().location().toString().equals(dim)) return l;
        }
        return null;
    }
}
