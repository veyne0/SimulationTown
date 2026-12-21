package com.simulationtown.buildlib.npc;

import com.buildlib.BuildLib;
import com.simulationtown.buildlib.api.NpcBuildApi;
import com.buildlib.structure.BlockData;
import com.buildlib.structure.BlockStateRotator;
import com.buildlib.structure.BuildingScanner;
import com.buildlib.structure.StructureNbtParser;
import com.simulationtown.building.BuildingData;
import com.simulationtown.NPC.NPC;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * NPC 建造任务 (SimulationTown 专属): NPC 走到工地 → 从自己背包扣材料 → 按节奏逐块放置.
 *
 * <h2>职责边界</h2>
 * 只负责"放置 + 扣料 + 进度回写"; 材料怎么进 NPC 背包 (玩家塞/别的系统补给) 是主模组的事.
 * 材料不足时进入 STUCK: 暂停放置 (走路照常), 按放置节奏间隔重试,
 * 背包补料后自动恢复 — 不需要外部干预.
 *
 * <h2>接入方式</h2>
 * <pre>{@code
 * NpcBuildTask task = NpcBuildTask.assign(npc, buildingData, serverLevel);   // buildingId → 自动解析 nbt 文件
 * task.cancel();   // 拆除建筑/解雇时取消
 * }</pre>
 *
 * <h2>放置规则</h2>
 * <ul>
 *   <li>旋转支持: 按 BuildingData.getRotationSteps() 预旋转所有方块 (位置 (lx,lz)→(lz,-lx) 迭代,
 *       状态走 {@link BlockStateRotator#rotateY}), 旋转后求 min 角对齐 bounds.min —
 *       与 AsyncBuildManager 的放置公式一致, 旋转建筑重建不走样</li>
 *   <li>原点 = 建筑包围盒 (BuildingData.getBuildingBounds) 的 min 角</li>
 *   <li>自下而上放置 (y 升序), 已是目标状态的方块直接跳过 (支持断点续建, 不重复扣料)</li>
 *   <li>BE 数据 (箱子内容等) 用 loadStatic 还原, 单块失败不影响整体</li>
 * </ul>
 *
 * <h2>持久化</h2>
 * 任务登记进 {@link NpcTaskStorage} (SavedData): 指派时写入, 每 10 块推进 index,
 * 完成/取消时清除. 服务器重启后 NpcTaskStorage 自动按 bindPos 重联续建.
 *
 * <h2>性能护栏</h2>
 * 每个任务每 tick 开销: 1 次 map 遍历 + 状态检查; 放块节奏由 /buildlib 配置的建造速度决定;
 * 寻路决策 {@link #NAV_INTERVAL}(40t) 才发一次, 近距离不寻路. 任务在服务器关闭时全部清空.
 */
@EventBusSubscriber(modid = "simulation_town")
public final class NpcBuildTask {

    /** 委派模式管理方块判定 → 注册给 buildlib (AsyncBuildManager 放置时筛方块用) */
    static {
        com.buildlib.api.BuildLibApi.managerBlockCheck = NpcBuildTask::isManagerBlock;
    }

    /** 每块间隔 (tick): 由 /buildlib 配置的建造速度换算 (≤20 格/秒时每 N tick 放 1 块) */
    private static int placeInterval() {
        double bps = com.simulationtown.GUI.buildlib_config_gui.blocksPerSecond;
        return bps <= 20 ? Math.max(1, (int) Math.round(20.0 / bps)) : 1;
    }

    /** 每 tick 连放几块: >20 格/秒时 1 tick 放多块 (100 格/秒 = 每 tick 5 块) */
    private static int blocksPerTick() {
        double bps = com.simulationtown.GUI.buildlib_config_gui.blocksPerSecond;
        return bps <= 20 ? 1 : Math.max(1, (int) Math.round(bps / 20.0));
    }

    private static final int NAV_INTERVAL = 40;
    private static final double WALK_RANGE = 6.0;   // 距工地中心小于此值视为到位

    /** 进行中的任务: npcUuid(字符串) → task (NPC 类是主模组的, 不能加字段, 用静态表挂任务) */
    private static final Map<String, NpcBuildTask> TASKS = new ConcurrentHashMap<>();

    private NpcBuildTask(String npcId, UUID npcUuid, BuildingData building, List<BlockData> blocks,
                         ServerLevel level, UUID ownerUuid, int resumeIndex) {
        this.npcId = npcId;
        this.npcUuid = npcUuid;
        this.building = building;
        this.blocks = blocks;
        this.level = level;
        this.ownerUuid = ownerUuid;
        this.index = Math.max(0, Math.min(resumeIndex, blocks.size()));
    }

    private final String npcId;             // 任务表 key (npc.getStringUUID())
    private final UUID npcUuid;             // 实体查找用
    private final BuildingData building;
    private final List<BlockData> blocks;   // 已按 y 升序排列
    private final ServerLevel level;        // 指派时的维度 (实体查找用)
    private BlockPos origin;                // bounds min 角
    private BlockPos siteCenter;            // 工地中心 (走路目标)
    private int index = 0;
    private int cooldown = 0;
    private int navCooldown = 0;
    private boolean wasStuck = false;
    private boolean notifiedOwner = false;  // 本轮停工是否已给 owner 发过缺料提示
    private Item missingItem = null;        // 停工时缺的材料 (UI 图标用; 可互换类时是该类代表物品)
    private String missingLabel = null;     // 停工时缺的材料可读名 (类需求显示 "木板")
    private boolean cancelled = false;
    private final UUID ownerUuid;           // 绑定玩家 (缺料聊天提示收件人), 可为 null

    // ==================== 接入 ====================

    /**
     * 给 NPC 指派建造任务. buildingId (如 "residence/house_a") 自动解析 nbt 文件;
     * 解析失败/包围盒缺失/没有可放方块返回 null 并记日志. 重复指派会覆盖旧任务.
     * 旋转量取 BuildingData.getRotationSteps().
     */
    public static NpcBuildTask assign(NPC npc, BuildingData building, ServerLevel level) {
        return assign(npc, building, level, 0, null);
    }

    /** 断点续建入口 (NpcTaskStorage 重联时调): resumeIndex = 已完成块数, 从那里继续 */
    public static NpcBuildTask assign(NPC npc, BuildingData building, ServerLevel level, int resumeIndex) {
        return assign(npc, building, level, resumeIndex, null);
    }

    /**
     * 带绑定玩家的指派: 建造中途材料不足时, 聊天栏提示 owner 去补料.
     * ownerUuid 可为 null (不提示). 每轮停工只提示一次: 补到料复工后再停工才会再提示;
     * owner 离线时每轮重试, 上线后补发.
     */
    public static NpcBuildTask assign(NPC npc, BuildingData building, ServerLevel level,
                                      int resumeIndex, UUID ownerUuid) {
        String id = building.getBuildingId();
        BoundingBox box = building.getBuildingBounds();
        if (id == null || id.isEmpty() || box == null) {
            BuildLib.LOGGER.warn("[NPC任务] 指派失败: 建筑未绑定 (id={} box={})", id, box);
            return null;
        }

        List<BlockData> blocks = parseBuilding(id, building.getPackPath());
        if (blocks == null || blocks.isEmpty()) {
            BuildLib.LOGGER.warn("[NPC任务] 指派失败: \"{}\" 解析不到可放方块", id);
            return null;
        }

        blocks = rotateBlocks(blocks, Math.floorMod(building.getRotationSteps(), 4));

        NpcBuildTask task = new NpcBuildTask(npc.getStringUUID(), npc.getUUID(), building, blocks,
            level, ownerUuid, resumeIndex);
        task.origin = new BlockPos(box.minX(), box.minY(), box.minZ());
        task.siteCenter = new BlockPos(box.getCenter().getX(), box.minY(), box.getCenter().getZ());
        TASKS.put(npc.getStringUUID(), task);
        NpcTaskStorage.record(level, npc.getUUID(), id, building.getBindPos(), task.index, ownerUuid);
        // 临时职业: 无业 NPC 开工 → Builder (建造完成/取消时设回"无");
        // 有正式职业的 (json job, 如 SHOPER) 不动, 盖完自己的店还要开店
        if (npc.job == null || npc.job.isEmpty()) npc.set_job("Builder");
        // 建造中标志: 闲逛/张望等杂项 Goal 看到它就让路 (registerGoals 里的包装判断),
        // 不然 RandomStrollGoal 会时不时把正在盖楼的 NPC 拽走, 和任务导航打架.
        // 走 NPC.set_npc_state: 字段 + watcher (客户端可见那份) 一起更新
        npc.set_npc_state("建造中");
        // 雇佣即传送: 直接把 NPC 摆到工地中心, 免去长途跋涉 (断点续建重联时 NPC 本来就在工地, 无感)
        npc.teleportTo(task.siteCenter.getX() + 0.5, task.siteCenter.getY(), task.siteCenter.getZ() + 0.5);
        npc.getNavigation().stop();
        BuildLib.LOGGER.info("[NPC任务] NPC {} 领取建筑 \"{}\" ({} 块, 旋转 {}, 起点 {}, 续建 {})",
            npc.getName().getString(), id, blocks.size(), building.getRotationSteps(),
            task.origin.toShortString(), task.index);
        return task;
    }

    /**
     * 预旋转全部方块并对齐到 0 基: 位置 (lx,lz)→(lz,-lx) 迭代 steps 次 (与 AsyncBuildManager 同公式),
     * 状态走 BlockStateRotator; x/y/z 三个轴都求 min 后整体平移到 (0,0,0) 基.
     *
     * <p>必须无条件对齐 (包括 steps=0 和 y 轴): 绑定写入的 buildingBounds 是含空气 padding 的
     * 世界包围盒 (worldBounds.min = 放置原点 + min(旋转后本地坐标)), 只有本地坐标对齐到 0 基,
     * "origin = bounds.min + 本地" 才能还原出 AsyncBuildManager 的真实世界位置 —
     * 否则 NPC 会整体偏移 (本地 min) 重盖一遍而不是续建.</p>
     */
    private static List<BlockData> rotateBlocks(List<BlockData> blocks, int steps) {
        steps = Math.floorMod(steps, 4);
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        List<BlockData> out = new ArrayList<>(blocks.size());
        for (BlockData b : blocks) {
            int lx = b.pos().getX(), ly = b.pos().getY(), lz = b.pos().getZ();
            for (int s = 0; s < steps; s++) {
                int nlx = lz;
                lz = -lx;
                lx = nlx;
            }
            minX = Math.min(minX, lx);
            minY = Math.min(minY, ly);
            minZ = Math.min(minZ, lz);
            out.add(new BlockData(new BlockPos(lx, ly, lz), BlockStateRotator.rotateY(b.state(), steps), b.blockEntityNbt()));
        }
        List<BlockData> aligned = new ArrayList<>(out.size());
        for (BlockData b : out) {
            aligned.add(new BlockData(b.pos().offset(-minX, -minY, -minZ), b.state(), b.blockEntityNbt()));
        }
        aligned.sort(Comparator.comparingInt((BlockData b) -> b.pos().getY())
            .thenComparingInt(b -> b.pos().getX())
            .thenComparingInt(b -> b.pos().getZ()));
        return aligned;
    }

    /** 取消任务 (拆除建筑/解雇 NPC 时调; 不存在的静默返回; 同时清持久化记录 + 临时 Builder 职业设回"无") */
    public static void cancel(String npcId) {
        NpcBuildTask t = TASKS.remove(npcId);
        if (t != null) {
            NpcTaskStorage.remove(t.building.getBindPos());
            t.restoreJobIfTemporary();
        }
    }

    /** 任务结束 (完成/取消) 后: 解除"建造中"标志; 临时 Builder 解除职业; 有正式职业 (如 SHOPER) 的不受影响 */
    private void restoreJobIfTemporary() {
        if (level.getEntity(npcUuid) instanceof NPC npc) {
            npc.set_npc_state(null);   // 任务结束, 解除建造中 (闲逛 Goal 恢复正常, watcher 同步回"空闲")
            if ("Builder".equals(npc.job)) {
                npc.unemploy_NPC();   // 只清临时 Builder; 正式职业 (job != "Builder") 自然跳过
            }
        }
    }

    /** 当前是否有进行中的任务 (UI 查询) */
    public static NpcBuildTask get(String npcId) {
        return TASKS.get(npcId);
    }

    /** 建造进度 0~1 (供 NpcBuildApi 查询) */
    public double progress() {
        return blocks.isEmpty() ? 1.0 : (double) index / blocks.size();
    }

    /** 是否处于"材料不足"停工状态 (UI 显示用) */
    public boolean isStuck() {
        return wasStuck;
    }

    /**
     * 剩余材料清单 (UI 显示用): 从当前进度到完工还需要多少个什么.
     * 口径和实际扣料一致 — 管理方块/免扣材料不计, 已放置的不算, 无对应物品不计;
     * 可互换类 (木板/原木/羊毛) 按类聚合, 图标取类内第一个物品. 数量降序.
     */
    public List<NpcBuildApi.MaterialNeed> remainingMaterials() {
        // 配置了不消耗材料 (/buildlib) → 没有缺口
        if (!com.simulationtown.GUI.buildlib_config_gui.consumeMaterials) return List.of();
        Map<String, NpcBuildApi.MaterialNeed> out = new java.util.LinkedHashMap<>();
        for (int i = index; i < blocks.size(); i++) {
            BlockData b = blocks.get(i);
            BlockState state = b.state();
            // 和 placeNext 同口径: 已在场的块不会扣料
            if (level != null && level.getBlockState(origin.offset(b.pos())).equals(state)) continue;
            if (isFreeMaterial(state)) continue;
            Item item = state.getBlock().asItem();
            if (item == Items.AIR) continue;
            MatClass cls = matchClass(state);
            String key;
            String group;
            Item icon;
            if (cls != null) {
                key = "#" + cls.label;        // 类需求按类聚合
                group = cls.label;
                icon = firstItemOf(cls);
            } else {
                key = item.toString();
                group = null;
                icon = item;
            }
            NpcBuildApi.MaterialNeed old = out.get(key);
            int count = (old == null ? 0 : old.count()) + 1;
            out.put(key, new NpcBuildApi.MaterialNeed(icon, count, group));
        }
        List<NpcBuildApi.MaterialNeed> sorted = new ArrayList<>(out.values());
        sorted.sort((a, b) -> b.count() - a.count());
        return sorted;
    }

    /** 类需求的代表物品 (类内第一个物品, 图标用); 类空返回橡木木板兜底 */
    private static Item firstItemOf(MatClass cls) {
        for (Item it : cls.items()) {
            return it;
        }
        return net.minecraft.world.item.Items.OAK_PLANKS;
    }

    /**
     * 未开工建筑的全量材料清单 (右键建筑卡片查看): 解析蓝图统计全部方块,
     * 免扣材料/管理方块不计, 可互换类按类聚合 (口径与 {@link #remainingMaterials()} 一致), 数量降序.
     * packPath = 建筑包 zip 路径; null = 旧散装文件. 解析失败返回空列表.
     */
    public static List<NpcBuildApi.MaterialNeed> fullMaterialBill(String buildingId, String packPath) {
        List<BlockData> blocks = parseBuilding(buildingId, packPath);
        if (blocks == null || blocks.isEmpty()) return List.of();
        Map<String, NpcBuildApi.MaterialNeed> out = new java.util.LinkedHashMap<>();
        for (BlockData b : blocks) {
            BlockState state = b.state();
            if (isFreeMaterial(state)) continue;
            Item item = state.getBlock().asItem();
            if (item == Items.AIR) continue;
            MatClass cls = matchClass(state);
            String key;
            String group;
            Item icon;
            if (cls != null) {
                key = "#" + cls.label;        // 类需求按类聚合
                group = cls.label;
                icon = firstItemOf(cls);
            } else {
                key = item.toString();
                group = null;
                icon = item;
            }
            NpcBuildApi.MaterialNeed old = out.get(key);
            int count = (old == null ? 0 : old.count()) + 1;
            out.put(key, new NpcBuildApi.MaterialNeed(icon, count, group));
        }
        List<NpcBuildApi.MaterialNeed> sorted = new ArrayList<>(out.values());
        sorted.sort((a, b) -> b.count() - a.count());
        return sorted;
    }

    /** 建筑身份字符串 (如 "residence/house_a"), UI 显示用 */
    public String getBuildingId() {
        return building.getBuildingId();
    }

    /** 停工缺料的可读名 (可互换类显示 "木板"; 没停工返回 null) */
    public String getMissingLabel() {
        return missingLabel;
    }

    /** 当前停工缺的材料 (没停工返回 null, UI 显示用) */
    public Item getMissingItem() {
        return wasStuck ? missingItem : null;
    }

    /**
     * 建筑蓝图解析. packPath 非空 = 从建筑包 zip 读 (内部 entry: category/name.nbt);
     * null/空 = 旧散装文件 (根目录/category/name.nbt). 失败返回 null.
     */
    private static List<BlockData> parseBuilding(String buildingId, String packPath) {
        int slash = buildingId.indexOf('/');
        if (slash <= 0 || slash == buildingId.length() - 1) return null;
        String cat = buildingId.substring(0, slash);
        String name = buildingId.substring(slash + 1);
        try {
            CompoundTag root;
            if (packPath != null && !packPath.isBlank()) {
                // 建筑包 (zip) 来源
                Path zip = com.buildlib.structure.BuildingScanner.resolvePackPath(packPath);
                if (zip == null) {
                    BuildLib.LOGGER.warn("[NPC任务] 建筑包不存在: {}", packPath);
                    return null;
                }
                byte[] data = com.buildlib.structure.BuildingScanner.readPackNbtBytes(zip, cat, name);
                if (data == null) {
                    BuildLib.LOGGER.warn("[NPC任务] 包内建筑不存在: {}!/{}", zip, buildingId);
                    return null;
                }
                root = StructureNbtParser.readNbtAuto(data);
            } else {
                // 旧散装文件来源 (内置建筑解包 / 手工放置)
                Path path = BuildingScanner.resolveNbtPath(new com.buildlib.structure.BuildingInfo(cat, name));
                if (path == null || !Files.exists(path)) {
                    BuildLib.LOGGER.warn("[NPC任务] nbt 文件不存在: {} ({})", buildingId, path);
                    return null;
                }
                root = NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap());
            }
            List<BlockData> list = new ArrayList<>(StructureNbtParser.parseBlocks(root));
            list.removeIf(b -> b.state().isAir());
            list.sort(Comparator.comparingInt((BlockData b) -> b.pos().getY())
                .thenComparingInt(b -> b.pos().getX())
                .thenComparingInt(b -> b.pos().getZ()));
            return list;
        } catch (IOException e) {
            BuildLib.LOGGER.error("[NPC任务] 读取 nbt 失败: {}", buildingId, e);
            return null;
        }
    }

    // ==================== 每 tick 驱动 ====================

    private static int boundsSyncTimer = 0;   // 未完工范围线框的推送计时 (每 20 tick)

    /**
     * 服务器关闭时清空内存任务表.
     * 单机"退到标题再重进世界"是同一个 JVM, 静态 TASKS 不清的话,
     * 残留的僵尸任务 (引用已关闭的 level/实体) 会让 NpcTaskStorage 的重联扫描
     * 看到"活任务已存在"而一直跳过 — 断点续建永远无法恢复.
     * 任务的重新挂载由 NpcTaskStorage 重联流程负责.
     */
    @SubscribeEvent
    public static void onServerStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent e) {
        TASKS.clear();
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post e) {
        // 未完工建筑 → 客户端持续黄色线框: 每秒把本维度内有任务的建筑包围盒推给玩家,
        // 任务结束 (盖完/取消/拆建筑) 后下一次推送不再包含 → 线框自动消失
        if (++boundsSyncTimer >= 20) {
            boundsSyncTimer = 0;
            syncOngoingBounds(e.getServer());
        }
        if (TASKS.isEmpty()) return;
        Iterator<Map.Entry<String, NpcBuildTask>> it = TASKS.entrySet().iterator();
        while (it.hasNext()) {
            NpcBuildTask task = it.next().getValue();
            // 任务记录指派时的维度; NPC 换维度/卸载则本 tick 跳过, 任务保留
            if (!(task.level.getEntity(task.npcUuid) instanceof NPC npc)) continue;
            task.tick(task.level, npc);
            if (task.cancelled || task.index >= task.blocks.size()) {
                task.restoreJobIfTemporary();   // 临时 Builder 设回"无" (正式职业如 SHOPER 保留)
                it.remove();
            }
        }
    }

    /**
     * 把"未完工建筑"的全量包围盒列表推给在线玩家 (按维度过滤).
     * 数据源 = 已登记的管理方块 (bindOngoingBuilding 登记, 维度 SavedData 持久化):
     * 只要绑定过蓝图且未完工就显示黄色线框, 不要求已雇佣; 完工/拆除后自动消失.
     */
    private static void syncOngoingBounds(net.minecraft.server.MinecraftServer server) {
        if (server == null) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!(player.level() instanceof ServerLevel sl)) continue;
            List<BoundingBox> boxes = new ArrayList<>();
            for (Long l : OngoingData.get(sl).positions) {
                BlockPos p = BlockPos.of(l);
                if (!sl.isLoaded(p)) continue;   // 区块没加载: 跳过, 别触发同步加载
                if (sl.getBlockEntity(p) instanceof BuildingData d) {
                    String id = d.getBuildingId();
                    if (id == null || id.isEmpty()) continue;   // 蓝图解绑 (拆除) → 不再显示
                    if (d.isBuildFinished()) continue;          // 完工 → 不再显示
                    BoundingBox b = d.getBuildingBounds();
                    if (b != null) boxes.add(b);
                }
            }
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(
                player, new com.buildlib.network.OngoingBoundsPayload(boxes));
        }
    }

    // ==================== 未完工建筑登记 (持续施工线框的数据源) ====================

    /** 已绑定蓝图的管理方块坐标 (每维度 SavedData "simulation_town_ongoing", 重启不丢) */
    public static final class OngoingData extends net.minecraft.world.level.saveddata.SavedData {
        public final Set<Long> positions = new java.util.HashSet<>();

        public static OngoingData load(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
            OngoingData d = new OngoingData();
            for (long v : tag.getLongArray("positions")) d.positions.add(v);
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
            tag.putLongArray("positions", positions.stream().mapToLong(Long::longValue).toArray());
            return tag;
        }

        public static OngoingData get(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(
                new net.minecraft.world.level.saveddata.SavedData.Factory<>(OngoingData::new, OngoingData::load, null),
                "simulation_town_ongoing");
        }
    }

    /** 蓝图绑定写入时登记 (listen_event.onBuildDone 调用); 重复登记无害 */
    public static void bindOngoingBuilding(ServerLevel level, BlockPos pos) {
        var d = OngoingData.get(level);
        if (d.positions.add(pos.asLong())) d.setDirty();
    }

    /** 拆除/解绑时移除 (building_ui 拆除回调调用); 没登记过无害 */
    public static void unbindOngoingBuilding(ServerLevel level, BlockPos pos) {
        var d = OngoingData.get(level);
        if (d.positions.remove(pos.asLong())) d.setDirty();
    }

    private void tick(ServerLevel level, NPC npc) {
        if (cancelled) return;

        // --- 天黑下班: go_home_goal(优先级 0)会把 NPC 带回家,
        //     本任务是独立 tick 任务不受 Goal 优先级约束, 必须自己让路, 否则两边抢导航来回徘徊 ---
        if (!npc.level().isDay()) return;

        // --- 雇主离线 → 停工 (MineColonies 式: 镇子只在主人在线时推进).
        //     也保证盖完瞬间雇主必然在线, 主程序事件里拿归属玩家不会为 null.
        //     ownerUuid 为空的任务 (无主) 不受此限制 ---
        if (ownerUuid != null && level.getServer() != null
                && level.getServer().getPlayerList().getPlayer(ownerUuid) == null) return;

        // --- 走路阶段: 每 NAV_INTERVAL 决策一次, 近距离不寻路 ---
        double distSq = npc.distanceToSqr(siteCenter.getX() + 0.5, siteCenter.getY() + 0.5, siteCenter.getZ() + 0.5);
        if (distSq > WALK_RANGE * WALK_RANGE) {
            if (--navCooldown <= 0) {
                navCooldown = NAV_INTERVAL;
                npc.getNavigation().moveTo(siteCenter.getX() + 0.5, siteCenter.getY(), siteCenter.getZ() + 0.5, 1.0);
            }
            return;
        }

        // --- 放置阶段: 按配置节奏放块 (含扣料) ---
        // 施工动作: 到场后持续摆臂 (每 6 tick = 一个完整挥手周期), 停工等料时也保留,
        // 表示"在岗施工" — 只在放块瞬间挥一下的话, 快节奏放块动画不停重置, 看不出动作
        if (index < blocks.size() && npc.tickCount % 6 == 0) {
            npc.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        }
        if (--cooldown > 0) return;
        cooldown = placeInterval();
        for (int i = 0, n = blocksPerTick(); i < n; i++) {
            placeNext(level, npc);
            if (wasStuck) break;   // 停工后不再连放, 等补料
        }
    }

    private void placeNext(ServerLevel level, NPC npc) {
        if (index >= blocks.size()) return;
        BlockData data = blocks.get(index);
        BlockPos pos = origin.offset(data.pos());
        var target = data.state();

        // 已是目标状态 (重建/续建) → 不扣料直接推进
        if (!level.getBlockState(pos).equals(target)) {
            // 管理方块 (建筑自带) / 免扣清单, 或配置了不消耗材料 (/buildlib) → 不扣料直接盖
            if (isFreeMaterial(target) || !com.simulationtown.GUI.buildlib_config_gui.consumeMaterials) {
                // fall through 到放置, 不扣料
            } else {
                // 扣材料 (可互换类: 木板/原木/羊毛任意变体都行)
                Item item = target.getBlock().asItem();
                if (item == Items.AIR) {
                    BuildLib.LOGGER.debug("[NPC任务] {} 无对应物品, 免扣料", target);
                } else if (!consume(npc, target)) {
                    if (!wasStuck) {
                        wasStuck = true;
                        BuildLib.LOGGER.info("[NPC任务] NPC {} 材料不足 ({}), 停工等补料", npcId, needLabel(target));
                    }
                    missingItem = item;
                    missingLabel = needLabel(target);
                    notifyOwnerIfNeeded(level, npc, target);
                    return;   // STUCK: 本 tick 不放, 冷却重置后自动重试
                }
            }
            wasStuck = false;
            notifiedOwner = false;   // 复工: 下轮再停工要重新提示
            missingItem = null;
            missingLabel = null;

            level.setBlock(pos, target, 3);

            // BE 数据还原 (箱子内容/告示牌文字等), 单块失败只记日志
            if (data.blockEntityNbt() != null && target.hasBlockEntity()) {
                try {
                    BlockEntity be = BlockEntity.loadStatic(pos, target, data.blockEntityNbt(), level.registryAccess());
                    if (be != null) level.setBlockEntity(be);
                } catch (Exception ex) {
                    BuildLib.LOGGER.warn("[NPC任务] {} BE 数据还原失败 (不影响方块)", pos.toShortString(), ex);
                }
            }
        }

        index++;
        // 进度回写 (BuildingData 的 setter 自带 setChanged 落盘); 每 10 块同步一次持久化 index
        building.setCompletion((double) index / blocks.size());
        if (index % 10 == 0) NpcTaskStorage.updateIndex(level, building.getBindPos(), index);
        if (index >= blocks.size()) {
            NpcTaskStorage.remove(building.getBindPos());
            building.setBuildFinished(true);
            building.setCompletion(1.0);
            TASKS.remove(npcId);          // 活跃表摘除 (之前漏调: 完工后任务每 tick 空转, 线框常驻)
            restoreJobIfTemporary();      // 解除"建造中" + 临时 Builder 职业设回无 (取消路径 cancel 有调, 完工路径漏了)
            BuildLib.LOGGER.info("[NPC任务] NPC {} 完成建筑 \"{}\"", npcId, building.getBuildingId());
            // 对外事件: 楼真正盖完那一刻通知主程序 (补算 GDP 等结算逻辑在这里做)
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new com.buildlib.api.BuildingFinishedEvent(
                level, building.getBindPos(), building.getBuildingId(), ownerUuid));
            // 完工提示 owner (在线才发; 离线就算了, 反正界面能看到)
            if (ownerUuid != null && level.getServer() != null) {
                ServerPlayer owner = level.getServer().getPlayerList().getPlayer(ownerUuid);
                if (owner != null) {
                    owner.sendSystemMessage(Component.literal(
                        shortName(building.getBuildingId()) + " 建造完成")
                        .withStyle(ChatFormatting.GREEN));
                }
            }
        }
    }

    /**
     * 扣一块材料: 可互换类 (木板/原木/羊毛) 匹配 NPC 背包里该类的任意变体,
     * 其余按精确物品匹配. 找不到返回 false (进入停工).
     */
    private boolean consume(NPC npc, BlockState target) {
        MatClass cls = matchClass(target);
        var inv = npc.getNpcInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.isEmpty()) continue;
            boolean hit = cls != null ? cls.matchItem(st) : st.is(target.getBlock().asItem());
            if (hit) {
                inv.removeItem(i, 1);   // SimpleContainer 没有 extractItem, 用 Container.removeItem
                return true;
            }
        }
        return false;
    }

    /**
     * 缺料提示绑定玩家: 本轮停工只发一次; owner 离线时不置位 (按放置节奏间隔重试),
     * 上线后下一轮补发. ownerUuid 为 null (未带 owner 指派) 时静默.
     * 顺带统计从当前进度到完工还需要多少个该材料, 一并告诉 owner.
     * 可互换类 (木板/原木/羊毛) 按类报: "需要 木板（橡木木板、云杉木板等任意一种）×N".
     */
    private void notifyOwnerIfNeeded(ServerLevel level, NPC npc, BlockState target) {
        if (notifiedOwner || ownerUuid == null) return;
        var server = level.getServer();
        if (server == null) return;
        ServerPlayer owner = server.getPlayerList().getPlayer(ownerUuid);
        if (owner == null) return;   // 不在线: 不置位, 下一轮再试
        notifiedOwner = true;
        owner.sendSystemMessage(Component.literal(
            npc.getName().getString() + " 正在建造 " + shortName(building.getBuildingId())
                + "，需要 " + needLabel(target) + needExamples(target) + " ×" + remainingCount(target))
            .withStyle(ChatFormatting.YELLOW));
    }

    /**
     * 从当前进度到完工还需要多少个"该需求" (管理方块/免扣材料不计入).
     * target 是可互换类 (木板/原木/羊毛) 时, 统计剩余方块中所有同类变体.
     */
    private int remainingCount(BlockState target) {
        MatClass cls = matchClass(target);
        Item exact = target.getBlock().asItem();
        int need = 0;
        for (int i = index; i < blocks.size(); i++) {
            BlockData d = blocks.get(i);
            BlockState s = d.state();
            if (isFreeMaterial(s)) continue;
            if (cls != null ? cls.matchState(s) : s.getBlock().asItem() == exact) need++;
        }
        return need;
    }

    /** 建筑显示名: "residence/测试住宅" → "测试住宅" */
    private static String shortName(String buildingId) {
        if (buildingId == null) return "";
        int slash = buildingId.indexOf('/');
        return slash < 0 ? buildingId : buildingId.substring(slash + 1);
    }

    /**
     * 建筑管理方块 (4 种分类方块) — 编在建筑 nbt 里, 建筑落地自带, NPC 免扣料直接放置.
     * 材料清单/扣料校验都要跳过它们; static 块把它注册给 buildlib 的 AsyncBuildManager 筛方块用.
     */
    public static boolean isManagerBlock(net.minecraft.world.level.block.state.BlockState state) {
        return state.getBlock() instanceof com.simulationtown.residence.residence_block
            || state.getBlock() instanceof com.simulationtown.industry.industry_block
            || state.getBlock() instanceof com.simulationtown.Agriculture.agriculture_block
            || state.getBlock() instanceof com.simulationtown.special.special_block;
    }

    /**
     * 免扣料清单: 这些方块 NPC 自己凭空放置, 不需要玩家喂给 NPC (装修类/易获取类材料).
     * 按方块匹配 (含 slab/stairs/wall 等变体); 花草树叶床用原版 tag 覆盖全部颜色/品种.
     */
    private static final Set<net.minecraft.world.level.block.Block> FREE_BLOCKS = Set.of(
        // 草与地被植物
        net.minecraft.world.level.block.Blocks.GRASS_BLOCK,
        net.minecraft.world.level.block.Blocks.TALL_GRASS,
        net.minecraft.world.level.block.Blocks.FERN,
        net.minecraft.world.level.block.Blocks.LARGE_FERN,
        // 泥土 / 滴水石块
        net.minecraft.world.level.block.Blocks.DIRT,
        net.minecraft.world.level.block.Blocks.DRIPSTONE_BLOCK,
        // 土径 / 耕地 (地形类, NPC 凭空放置, 不要求玩家喂)
        net.minecraft.world.level.block.Blocks.DIRT_PATH,
        net.minecraft.world.level.block.Blocks.FARMLAND,
        // 海晶灯 (装修照明类)
        net.minecraft.world.level.block.Blocks.SEA_LANTERN,
        // 泥砖系 (小屋常用)
        net.minecraft.world.level.block.Blocks.MUD_BRICKS,
        net.minecraft.world.level.block.Blocks.MUD_BRICK_STAIRS,
        net.minecraft.world.level.block.Blocks.MUD_BRICK_SLAB,
        net.minecraft.world.level.block.Blocks.MUD_BRICK_WALL,
        net.minecraft.world.level.block.Blocks.PACKED_MUD,
        // 装饰五金
        net.minecraft.world.level.block.Blocks.IRON_BARS,
        // 石英系
        net.minecraft.world.level.block.Blocks.QUARTZ_BLOCK,
        net.minecraft.world.level.block.Blocks.QUARTZ_PILLAR,
        net.minecraft.world.level.block.Blocks.QUARTZ_BRICKS,
        net.minecraft.world.level.block.Blocks.CHISELED_QUARTZ_BLOCK,
        net.minecraft.world.level.block.Blocks.QUARTZ_SLAB,
        net.minecraft.world.level.block.Blocks.QUARTZ_STAIRS,
        // 海晶石系
        net.minecraft.world.level.block.Blocks.PRISMARINE,
        net.minecraft.world.level.block.Blocks.PRISMARINE_BRICKS,
        net.minecraft.world.level.block.Blocks.DARK_PRISMARINE,
        net.minecraft.world.level.block.Blocks.PRISMARINE_SLAB,
        net.minecraft.world.level.block.Blocks.PRISMARINE_STAIRS,
        net.minecraft.world.level.block.Blocks.PRISMARINE_BRICK_SLAB,
        net.minecraft.world.level.block.Blocks.PRISMARINE_BRICK_STAIRS,
        net.minecraft.world.level.block.Blocks.DARK_PRISMARINE_SLAB,
        net.minecraft.world.level.block.Blocks.DARK_PRISMARINE_STAIRS,
        net.minecraft.world.level.block.Blocks.PRISMARINE_WALL,
        // 1.21.1 海晶石只有 PRISMARINE_WALL 一种墙, 没有 brick/dark 墙
        // 黑石系
        net.minecraft.world.level.block.Blocks.BLACKSTONE,
        net.minecraft.world.level.block.Blocks.POLISHED_BLACKSTONE,
        net.minecraft.world.level.block.Blocks.POLISHED_BLACKSTONE_BRICKS,
        net.minecraft.world.level.block.Blocks.CHISELED_POLISHED_BLACKSTONE,
        net.minecraft.world.level.block.Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS,
        net.minecraft.world.level.block.Blocks.GILDED_BLACKSTONE,
        net.minecraft.world.level.block.Blocks.BLACKSTONE_SLAB,
        net.minecraft.world.level.block.Blocks.BLACKSTONE_STAIRS,
        net.minecraft.world.level.block.Blocks.BLACKSTONE_WALL,
        net.minecraft.world.level.block.Blocks.POLISHED_BLACKSTONE_SLAB,
        net.minecraft.world.level.block.Blocks.POLISHED_BLACKSTONE_STAIRS,
        net.minecraft.world.level.block.Blocks.POLISHED_BLACKSTONE_WALL,
        net.minecraft.world.level.block.Blocks.POLISHED_BLACKSTONE_BRICK_SLAB,
        net.minecraft.world.level.block.Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS,
        net.minecraft.world.level.block.Blocks.POLISHED_BLACKSTONE_BRICK_WALL,
        // 功能方块
        net.minecraft.world.level.block.Blocks.FURNACE,
        net.minecraft.world.level.block.Blocks.CRAFTING_TABLE,
        net.minecraft.world.level.block.Blocks.BOOKSHELF,
        net.minecraft.world.level.block.Blocks.CHEST,
        net.minecraft.world.level.block.Blocks.TRAPPED_CHEST,
        // 照明与容器
        net.minecraft.world.level.block.Blocks.LANTERN,
        net.minecraft.world.level.block.Blocks.SOUL_LANTERN,
        net.minecraft.world.level.block.Blocks.TORCH,
        net.minecraft.world.level.block.Blocks.WALL_TORCH,
        net.minecraft.world.level.block.Blocks.SOUL_TORCH,
        net.minecraft.world.level.block.Blocks.SOUL_WALL_TORCH,
        net.minecraft.world.level.block.Blocks.REDSTONE_TORCH,
        net.minecraft.world.level.block.Blocks.REDSTONE_WALL_TORCH,
        net.minecraft.world.level.block.Blocks.BARREL
    );

    /**
     * 可互换材料类: 需求按方块 tag/集合归类, 扣料时 NPC 背包里该类下任意变体都能扣 —
     * 建筑要"木板"时, 橡木/云杉/丛林木板随到随用. 缺料提示也按类报 ("木板...任意一种").
     * 物品侧支持三种定义: item tag / 显式集合 / 从方块集合推导 (原版无对应 item tag 时).
     * 方块侧支持: block tag (可带排除 tag) / 显式集合.
     * tag 与注册表都惰性解析, 首次访问时才读 (类加载发生在 mod 构造期, 那时 tag 尚未绑定).
     */
    private static final class MatClass {
        final String label;
        final TagKey<Block> blockTag;      // 方块侧: tag (可带 excludeTag) ...
        final TagKey<Block> excludeTag;    //       ... 排除的子 tag (通用 STAIRS/SLABS 排除木系用)
        final Set<Block> blockSet;         //       ... 或显式集合 (二选一)
        final TagKey<Item> itemTag;        // 物品侧: tag, 无则从方块侧推导
        private Set<Block> blocksCache;
        private Set<Item> itemsCache;

        MatClass(String label, TagKey<Block> blockTag, TagKey<Block> excludeTag,
                 Set<Block> blockSet, TagKey<Item> itemTag) {
            this.label = label;
            this.blockTag = blockTag;
            this.excludeTag = excludeTag;
            this.blockSet = blockSet;
            this.itemTag = itemTag;
        }

        boolean matchState(BlockState s) {
            if (blockSet != null) return blockSet.contains(s.getBlock());
            return s.is(blockTag) && (excludeTag == null || !s.is(excludeTag));
        }

        boolean matchItem(ItemStack st) {
            return items().contains(st.getItem());
        }

        /** 方块集合: 显式集合, 或 block tag 成员减排除项 (惰性缓存) */
        Set<Block> blocks() {
            if (blockSet != null) return blockSet;
            if (blocksCache == null) {
                Set<Block> out = new java.util.LinkedHashSet<>();
                if (blockTag != null) {
                    for (var h : net.minecraft.core.registries.BuiltInRegistries.BLOCK.getTagOrEmpty(blockTag)) {
                        out.add(h.value());
                    }
                }
                if (excludeTag != null) {
                    out.removeIf(b -> b.defaultBlockState().is(excludeTag));
                }
                blocksCache = out;
            }
            return blocksCache;
        }

        /** 物品集合: item tag 成员, 或从方块集合推导 asItem (惰性缓存) */
        Set<Item> items() {
            if (itemsCache == null) {
                Set<Item> out = new java.util.LinkedHashSet<>();
                if (itemTag != null) {
                    for (var h : net.minecraft.core.registries.BuiltInRegistries.ITEM.getTagOrEmpty(itemTag)) {
                        out.add(h.value());
                    }
                } else {
                    for (Block b : blocks()) {
                        if (b.asItem() != Items.AIR) out.add(b.asItem());
                    }
                }
                itemsCache = out;
            }
            return itemsCache;
        }
    }

    /** 用一对 block/item tag 定义 (原版 tag 齐全的家族) */
    private static MatClass ofTags(String label, TagKey<Block> b, TagKey<Item> i) {
        return new MatClass(label, b, null, null, i);
    }

    /** 用方块集合定义, 物品侧自动从方块推导 */
    private static MatClass ofBlocks(String label, Set<Block> blocks) {
        return new MatClass(label, null, null, blocks, null);
    }

    /** 用 block tag 定义, 物品侧从方块成员推导 */
    private static MatClass ofBlockTag(String label, TagKey<Block> b) {
        return new MatClass(label, b, null, null, null);
    }

    /** 用 block tag 定义但排除子 tag (通用 STAIRS/SLABS 含木系, 排除后避免木石互扣) */
    private static MatClass ofBlockTagExcluding(String label, TagKey<Block> base, TagKey<Block> exclude) {
        return new MatClass(label, base, exclude, null, null);
    }

    private static List<MatClass> EQUIV_CLASSES;

    /** 可互换类清单, 首次使用时构建 (mod 构造期 tag 未绑定, 不能提前读注册表) */
    private static List<MatClass> equivClasses() {
        if (EQUIV_CLASSES == null) {
            List<MatClass> l = new ArrayList<>();
            // ---- 木系 (原版 tag 齐全) ----
            l.add(ofTags("木板", BlockTags.PLANKS, net.minecraft.tags.ItemTags.PLANKS));
            l.add(ofTags("原木", BlockTags.LOGS, net.minecraft.tags.ItemTags.LOGS));
            l.add(ofTags("木楼梯", BlockTags.WOODEN_STAIRS, net.minecraft.tags.ItemTags.WOODEN_STAIRS));
            l.add(ofTags("木台阶", BlockTags.WOODEN_SLABS, net.minecraft.tags.ItemTags.WOODEN_SLABS));
            l.add(ofTags("木门", BlockTags.WOODEN_DOORS, net.minecraft.tags.ItemTags.WOODEN_DOORS));
            l.add(ofTags("活板门", BlockTags.WOODEN_TRAPDOORS, net.minecraft.tags.ItemTags.WOODEN_TRAPDOORS));
            l.add(ofTags("木栅栏", BlockTags.WOODEN_FENCES, net.minecraft.tags.ItemTags.WOODEN_FENCES));
            l.add(ofTags("栅栏门", BlockTags.FENCE_GATES, net.minecraft.tags.ItemTags.FENCE_GATES));
            l.add(ofTags("木按钮", BlockTags.WOODEN_BUTTONS, net.minecraft.tags.ItemTags.WOODEN_BUTTONS));
            l.add(ofTags("木压力板", BlockTags.WOODEN_PRESSURE_PLATES, net.minecraft.tags.ItemTags.WOODEN_PRESSURE_PLATES));
            // ---- 石系形状 (通用 STAIRS/SLABS/WALLS, 楼梯和台阶排除木系) ----
            l.add(ofBlockTagExcluding("石楼梯", BlockTags.STAIRS, BlockTags.WOODEN_STAIRS));
            l.add(ofBlockTagExcluding("石台阶", BlockTags.SLABS, BlockTags.WOODEN_SLABS));
            l.add(ofTags("墙", BlockTags.WALLS, net.minecraft.tags.ItemTags.WALLS));
            // ---- 石系方块本体 (原版无家族 tag, 显式集合) ----
            l.add(ofBlocks("石头系", Set.of(
                Blocks.STONE, Blocks.SMOOTH_STONE, Blocks.COBBLESTONE, Blocks.MOSSY_COBBLESTONE,
                Blocks.STONE_BRICKS, Blocks.MOSSY_STONE_BRICKS, Blocks.CRACKED_STONE_BRICKS, Blocks.CHISELED_STONE_BRICKS,
                Blocks.ANDESITE, Blocks.POLISHED_ANDESITE, Blocks.DIORITE, Blocks.POLISHED_DIORITE,
                Blocks.GRANITE, Blocks.POLISHED_GRANITE,
                Blocks.DEEPSLATE, Blocks.COBBLED_DEEPSLATE, Blocks.POLISHED_DEEPSLATE,
                Blocks.DEEPSLATE_BRICKS, Blocks.CRACKED_DEEPSLATE_BRICKS, Blocks.DEEPSLATE_TILES,
                Blocks.CRACKED_DEEPSLATE_TILES, Blocks.CHISELED_DEEPSLATE,
                Blocks.TUFF, Blocks.CHISELED_TUFF, Blocks.POLISHED_TUFF, Blocks.TUFF_BRICKS, Blocks.CHISELED_TUFF_BRICKS,
                Blocks.CALCITE,
                Blocks.BLACKSTONE, Blocks.POLISHED_BLACKSTONE, Blocks.POLISHED_BLACKSTONE_BRICKS,
                Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS, Blocks.CHISELED_POLISHED_BLACKSTONE, Blocks.GILDED_BLACKSTONE,
                Blocks.BASALT, Blocks.POLISHED_BASALT, Blocks.SMOOTH_BASALT
            )));
            l.add(ofBlocks("砂岩系", Set.of(
                Blocks.SANDSTONE, Blocks.CUT_SANDSTONE, Blocks.CHISELED_SANDSTONE, Blocks.SMOOTH_SANDSTONE,
                Blocks.RED_SANDSTONE, Blocks.CUT_RED_SANDSTONE, Blocks.CHISELED_RED_SANDSTONE, Blocks.SMOOTH_RED_SANDSTONE
            )));
            l.add(ofBlocks("石英系", Set.of(
                Blocks.QUARTZ_BLOCK, Blocks.SMOOTH_QUARTZ, Blocks.QUARTZ_BRICKS,
                Blocks.QUARTZ_PILLAR, Blocks.CHISELED_QUARTZ_BLOCK
            )));
            l.add(ofBlocks("下界砖系", Set.of(
                Blocks.NETHER_BRICKS, Blocks.CRACKED_NETHER_BRICKS,
                Blocks.CHISELED_NETHER_BRICKS, Blocks.RED_NETHER_BRICKS
            )));
            l.add(ofBlocks("海晶系", Set.of(Blocks.PRISMARINE, Blocks.PRISMARINE_BRICKS, Blocks.DARK_PRISMARINE)));
            l.add(ofBlocks("紫珀系", Set.of(Blocks.PURPUR_BLOCK, Blocks.PURPUR_PILLAR)));
            // ---- 上色系 ----
            l.add(ofTags("陶瓦", BlockTags.TERRACOTTA, net.minecraft.tags.ItemTags.TERRACOTTA));
            l.add(ofBlockTag("混凝土粉末", BlockTags.CONCRETE_POWDER));
            l.add(ofBlocks("混凝土", Set.of(
                Blocks.WHITE_CONCRETE, Blocks.ORANGE_CONCRETE, Blocks.MAGENTA_CONCRETE, Blocks.LIGHT_BLUE_CONCRETE,
                Blocks.YELLOW_CONCRETE, Blocks.LIME_CONCRETE, Blocks.PINK_CONCRETE, Blocks.GRAY_CONCRETE,
                Blocks.LIGHT_GRAY_CONCRETE, Blocks.CYAN_CONCRETE, Blocks.PURPLE_CONCRETE, Blocks.BLUE_CONCRETE,
                Blocks.BROWN_CONCRETE, Blocks.GREEN_CONCRETE, Blocks.RED_CONCRETE, Blocks.BLACK_CONCRETE
            )));
            l.add(ofBlocks("玻璃", Set.of(
                Blocks.GLASS,
                Blocks.WHITE_STAINED_GLASS, Blocks.ORANGE_STAINED_GLASS, Blocks.MAGENTA_STAINED_GLASS,
                Blocks.LIGHT_BLUE_STAINED_GLASS, Blocks.YELLOW_STAINED_GLASS, Blocks.LIME_STAINED_GLASS,
                Blocks.PINK_STAINED_GLASS, Blocks.GRAY_STAINED_GLASS, Blocks.LIGHT_GRAY_STAINED_GLASS,
                Blocks.CYAN_STAINED_GLASS, Blocks.PURPLE_STAINED_GLASS, Blocks.BLUE_STAINED_GLASS,
                Blocks.BROWN_STAINED_GLASS, Blocks.GREEN_STAINED_GLASS, Blocks.RED_STAINED_GLASS,
                Blocks.BLACK_STAINED_GLASS
            )));
            l.add(ofBlocks("玻璃板", Set.of(
                Blocks.GLASS_PANE,
                Blocks.WHITE_STAINED_GLASS_PANE, Blocks.ORANGE_STAINED_GLASS_PANE, Blocks.MAGENTA_STAINED_GLASS_PANE,
                Blocks.LIGHT_BLUE_STAINED_GLASS_PANE, Blocks.YELLOW_STAINED_GLASS_PANE, Blocks.LIME_STAINED_GLASS_PANE,
                Blocks.PINK_STAINED_GLASS_PANE, Blocks.GRAY_STAINED_GLASS_PANE, Blocks.LIGHT_GRAY_STAINED_GLASS_PANE,
                Blocks.CYAN_STAINED_GLASS_PANE, Blocks.PURPLE_STAINED_GLASS_PANE, Blocks.BLUE_STAINED_GLASS_PANE,
                Blocks.BROWN_STAINED_GLASS_PANE, Blocks.GREEN_STAINED_GLASS_PANE, Blocks.RED_STAINED_GLASS_PANE,
                Blocks.BLACK_STAINED_GLASS_PANE
            )));
            // ---- 羊毛系 ----
            l.add(ofTags("地毯", BlockTags.WOOL_CARPETS, net.minecraft.tags.ItemTags.WOOL_CARPETS));
            l.add(ofTags("羊毛", BlockTags.WOOL, net.minecraft.tags.ItemTags.WOOL));
            EQUIV_CLASSES = List.copyOf(l);
        }
        return EQUIV_CLASSES;
    }

    /** 这个方块属于哪个可互换类 (不属于任何类返回 null = 精确物品) */
    private static MatClass matchClass(BlockState state) {
        for (MatClass c : equivClasses()) {
            if (c.matchState(state)) return c;
        }
        return null;
    }

    /**
     * 免扣料判定: 管理方块 (建筑自带) + 免扣清单 + 花草/树叶/床 (原版 tag 覆盖全部颜色品种) + 铜块系.
     * 这些方块 NPC 凭空放置, 不从背包扣, 材料清单里也不出现.
     */
    private static boolean isFreeMaterial(BlockState state) {
        if (isManagerBlock(state)
            || FREE_BLOCKS.contains(state.getBlock())
            || state.is(BlockTags.FLOWERS)
            || state.is(BlockTags.LEAVES)
            || state.is(BlockTags.BEDS)) return true;
        // 铜块系 (铜块/切制铜/氧化四阶段/涂蜡/楼梯/台阶/墙全套): 按 id 匹配, 矿石除外
        String id = state.getBlock().getDescriptionId();   // 如 block.minecraft.cut_copper_stairs
        return id.startsWith("block.minecraft.") && id.contains("copper") && !id.contains("ore");
    }

    /** 需求的可读名: 类 → "木板", 精确物品 → 物品名 */
    private static String needLabel(BlockState target) {
        MatClass cls = matchClass(target);
        return cls != null ? cls.label
            : new ItemStack(target.getBlock().asItem()).getHoverName().getString();
    }

    /** 类需求提示优先列举的常见方块: 石头系先报"圆石、石头", 别报裂纹磨制黑石砖这种生僻货 */
    private static final List<net.minecraft.world.level.block.Block> EXAMPLE_PREF = List.of(
        net.minecraft.world.level.block.Blocks.COBBLESTONE, net.minecraft.world.level.block.Blocks.STONE,
        net.minecraft.world.level.block.Blocks.OAK_PLANKS, net.minecraft.world.level.block.Blocks.OAK_LOG,
        net.minecraft.world.level.block.Blocks.SANDSTONE, net.minecraft.world.level.block.Blocks.QUARTZ_BLOCK,
        net.minecraft.world.level.block.Blocks.NETHER_BRICKS, net.minecraft.world.level.block.Blocks.PRISMARINE,
        net.minecraft.world.level.block.Blocks.PURPUR_BLOCK
    );

    /** 类需求在提示里列的例子: "圆石、石头等任意一种"; 精确物品返回 "" */
    private static String needExamples(BlockState target) {
        MatClass cls = matchClass(target);
        if (cls == null) return "";
        List<Item> picks = new ArrayList<>();
        // 先挑常见方块 (且属于该类)
        for (Block b : EXAMPLE_PREF) {
            Item it = b.asItem();
            if (it != Items.AIR && cls.items().contains(it) && !picks.contains(it)) {
                picks.add(it);
                if (picks.size() == 3) break;
            }
        }
        // 不够 3 个再按类内原顺序补齐
        for (Item it : cls.items()) {
            if (picks.size() == 3) break;
            if (!picks.contains(it)) picks.add(it);
        }
        if (picks.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("（");
        for (int i = 0; i < picks.size(); i++) {
            if (i > 0) sb.append("、");
            sb.append(new ItemStack(picks.get(i)).getHoverName().getString());
        }
        sb.append("等任意一种）");
        return sb.toString();
    }
}
