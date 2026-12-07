package com.simulationtown.GUI;

import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import com.simulationtown.NPC.NPC;
import com.simulationtown.SimulationTown;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

/**
 * NPC 的装备 + 背包界面（白玻璃主题），替代原来的原版箱子界面。
 *
 * <p>数据层零成本：盔甲/主手/副手用 Mob 自带的 {@code getItemBySlot/setItemSlot}
 * （NBT 自动持久化，NPC 实体不用写任何存储代码）；背包是 NPC 的
 * {@code inventory}（SimpleContainer）。</p>
 *
 * <p>槽位机制：LDLib2 的 {@code ItemSlot.bind(vanilla Slot)} 会被
 * {@code ModularUIContainerMenu} 收集进原版菜单做标准同步与点击交互，
 * 和 {@code ChestMenu.threeRows} 同一套机制——两端各自构建 UI，
 * 菜单自动把服务端槽位内容广播到客户端。</p>
 *
 * <p>入口：npc_GUI 的「打开背包」按钮 → {@link #open}。</p>
 */
@EventBusSubscriber(modid = "simulation_town")
public class npc_inventory_gui {

    public static final ResourceLocation UI_ID =
            ResourceLocation.fromNamespaceAndPath("simulation_town", "npc_inventory");

    @SubscribeEvent
    public static void onCommonSetup(FMLCommonSetupEvent event) {
        PlayerUIMenuType.register(UI_ID, Holder::new);
    }

    // ------------------------------------------------------------------ 入口

    /** npc_GUI 的「打开背包」按钮调这个。 */
    public static void open(ServerPlayer sp, NPC npc) {
        if (npc == null) {
            sp.sendSystemMessage(Component.literal("找不到这个 NPC").withStyle(net.minecraft.ChatFormatting.RED));
            return;
        }
        // 和 npc_GUI 同一套定位机制: 附件记录 NPC uuid, 两端 build 时各自查回
        sp.setData(SimulationTown.NPC_TALKING, npc.getUUID());
        PlayerUIMenuType.openUI(sp, UI_ID);
    }

    /** 从玩家身上找回当前交谈的 NPC（复用 npc_GUI 的查找）。 */
    private static NPC find(Player player) {
        return npc_GUI.find(player);
    }

    // ------------------------------------------------------------------ 调试日志

    /**
     * 调试用槽位: 任何写入/取走都打日志.
     * 线程名直接区分端 (Server thread / Render thread);
     * 若客户端点的格和服务端实际 set 的格类型对不上, 就是两端槽位表错位.
     */
    private static class DebugSlot extends Slot {
        /** 容器内索引 (构造参数; menu 的 index 是另一个概念). */
        final int slotIdx;

        DebugSlot(Container container, int index) {
            super(container, index, 0, 0);
            this.slotIdx = index;
        }

        private void log(String action, ItemStack stack) {
            SimulationTown.LOGGER.info("[InvUI] {} slotIdx={} menuIdx={} cont={} item={} thread={}",
                    action, slotIdx, index, container.getClass().getSimpleName(),
                    stack.isEmpty() ? "EMPTY" : stack.getCount() + "x" + stack.getItem(),
                    Thread.currentThread().getName());
        }

        @Override
        public void set(ItemStack stack) {
            log("SET", stack);
            super.set(stack);
        }

        @Override
        public ItemStack remove(int amount) {
            log("REMOVE", getItem());
            return super.remove(amount);
        }

        @Override
        public java.util.Optional<ItemStack> tryRemove(int amount, int decrement, Player player) {
            log("TRY_REMOVE", getItem());
            return super.tryRemove(amount, decrement, player);
        }
    }

    // ------------------------------------------------------------------ 装备桥容器

    /** 装备槽顺序: 头 / 胸 / 腿 / 脚 / 副手 / 主手。 */
    private static final EquipmentSlot[] EQUIP_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
            EquipmentSlot.OFFHAND, EquipmentSlot.MAINHAND };

    /**
     * 6 格桥容器: 读写全部转发到 Mob 自带装备槽。
     * 菜单的槽位同步靠 broadcastChanges 差异比对, 桥容器不需要任何事件通知;
     * setItemSlot 顺带处理装备音效/属性重算, 和生物自己换装完全一致。
     */
    private static class NpcEquipmentContainer implements Container {
        /**
         * 客户端 NPC 未同步好时为 null: 此时是"哑槽", 只为保持两端菜单槽位数一致
         * (槽位数不一致会让点击索引错位 → 物品串位/消失).
         */
        private final NPC npc;

        NpcEquipmentContainer(NPC npc) {
            this.npc = npc;
        }

        @Override
        public int getContainerSize() {
            return 6;
        }

        @Override
        public ItemStack getItem(int i) {
            return npc == null ? ItemStack.EMPTY : npc.getItemBySlot(EQUIP_SLOTS[i]);
        }

        @Override
        public void setItem(int i, ItemStack stack) {
            if (npc != null) {
                npc.setItemSlot(EQUIP_SLOTS[i], stack);
            }
        }

        @Override
        public ItemStack removeItem(int i, int amount) {
            ItemStack cur = getItem(i);
            if (cur.isEmpty()) {
                return ItemStack.EMPTY;
            }
            ItemStack taken = cur.split(amount);
            setItem(i, cur);
            return taken;
        }

        @Override
        public ItemStack removeItemNoUpdate(int i) {
            ItemStack cur = getItem(i);
            setItem(i, ItemStack.EMPTY);
            return cur;
        }

        @Override
        public boolean stillValid(Player player) {
            return npc != null && npc.isAlive();
        }

        @Override
        public void setChanged() {
            // 菜单广播靠差异比对, 桥容器无需通知
        }

        @Override
        public boolean isEmpty() {
            for (int i = 0; i < 6; i++) {
                if (!getItem(i).isEmpty()) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public void clearContent() {
            for (int i = 0; i < 6; i++) {
                setItem(i, ItemStack.EMPTY);
            }
        }
    }

    /**
     * 装备槽: 直接覆写 mayPlace (菜单放置的必经检查点).
     * 盔甲格只收"穿上后落到这个槽位"的装备 (Equipable 判定, 盔甲/鞘翅等都适用),
     * 主手/副手格不限, 什么都能拿.
     */
    private static class EquipSlot extends DebugSlot {
        private final EquipmentSlot want;

        EquipSlot(Container container, int index) {
            super(container, index);
            this.want = EQUIP_SLOTS[index];
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            if (stack.isEmpty()) {
                return true;
            }
            if (want == EquipmentSlot.MAINHAND || want == EquipmentSlot.OFFHAND) {
                return true;
            }
            net.minecraft.world.item.Equipable equipable = net.minecraft.world.item.Equipable.get(stack);
            return equipable != null && equipable.getEquipmentSlot() == want;
        }
    }

    // ------------------------------------------------------------------ 界面

    /** 装备格单字标签 (与槽位一一垂直对齐). */
    private static final String[] EQUIP_LABELS = {"头", "胸", "腿", "脚", "副", "主"};

    /** 装备区: 上方一行单字标注 + 下方 6 个装备格. */
    private static UIElement equipArea(NPC npc) {
        UIElement col = new UIElement();
        col.layout(l -> l.flexDirection(FlexDirection.COLUMN).gapAll(2));

        UIElement labels = new UIElement();
        labels.layout(l -> l.flexDirection(FlexDirection.ROW).height(9).gapAll(2));
        col.addChild(labels);
        for (String text : EQUIP_LABELS) {
            Label label = new Label();
            label.layout(l -> l.width(18).height(9));
            label.setText(Component.literal(text).withStyle(net.minecraft.ChatFormatting.GRAY));
            labels.addChild(label);
        }

        UIElement slots = new UIElement();
        slots.layout(l -> l.flexDirection(FlexDirection.ROW).height(18).gapAll(2));
        col.addChild(slots);
        for (int i = 0; i < 6; i++) {
            ItemSlot slot = new ItemSlot();
            slot.layout(l -> l.width(18).height(18));
            slot.bind(new EquipSlot(new NpcEquipmentContainer(npc), i));
            // 主手(i=5)/副手(i=4): 屏蔽 shift 快速转移 (LDLib2 快移判定 = acceptQuickMove && mayPlace),
            // 否则 shift 放建筑材料会先塞进手格; 手动拖放不受影响
            if (i >= 4) {
                slot.getSlotStyle().acceptQuickMove(false);
                // LDLib2 的 acceptQuickMove 读 getComputed 样式缓存, 而该缓存只在客户端布局时解析;
                // 快速转移判定跑在服务端 → 服务端读到的永远是初始值 true。
                // 这里在服务端手动解析一次样式, 让 false 真正生效。
                slot.getStyleBag().compute(0);
            }
            slots.addChild(slot);
        }
        return col;
    }

    /** 一条 9 格背包行: 格号 = firstIndex + col (注意传的是起始格号, 不是行号). */
    private static UIElement slotRow(Container container, int firstIndex) {
        UIElement line = new UIElement();
        line.layout(l -> l.flexDirection(FlexDirection.ROW).height(18).gapAll(2));
        for (int col = 0; col < 9; col++) {
            ItemSlot slot = new ItemSlot();
            slot.layout(l -> l.width(18).height(18));
            slot.bind(new DebugSlot(container, firstIndex + col));
            line.addChild(slot);
        }
        return line;
    }

    /** 分节小标签 (分隔线用). */
    private static Label sectionLabel(String text) {
        Label label = new Label();
        label.layout(l -> l.height(10));
        label.setText(Component.literal(text).withStyle(net.minecraft.ChatFormatting.GRAY));
        return label;
    }

    private static ModularUI build(Player player) {
        // npc 可能为 null (客户端附件/实体未同步好): 槽位结构必须无条件创建,
        // 用哑容器占位, 保证两端菜单槽位数一致, 点击索引才不错位 (错位会导致物品串位/消失)
        final NPC npc = find(player);
        final Container npcBag = npc == null ? new net.minecraft.world.SimpleContainer(27) : npc.getNpcInventory();
        SimulationTown.LOGGER.info("[InvUI] build: side={} npc={} bag={}",
                player.level().isClientSide ? "CLIENT" : "SERVER",
                npc == null ? "null(找不到!)" : npc.getUUID(),
                npcBag.getClass().getSimpleName());

        UIElement root = new UIElement();
        root.addClass("panel_bg");
        root.layout(l -> l.flexDirection(FlexDirection.COLUMN)
                .width(196).height(256).paddingAll(8).gapAll(4));

        // 标题: NPC 名字
        Label title = new Label();
        title.layout(l -> l.height(12));
        title.bind(com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.DataBindingBuilder.componentS2C(
                () -> npc == null ? Component.literal("（找不到这个 NPC）") : npc.getName()).build());
        root.addChild(title);

        // 装备区: 单字标注 + 6 格一行
        root.addChild(equipArea(npc));

        // NPC 背包: 27 格 (3 行 x 9)
        root.addChild(sectionLabel("NPC 背包"));
        UIElement npcBagArea = new UIElement();
        npcBagArea.layout(l -> l.flexDirection(FlexDirection.COLUMN).gapAll(2));
        root.addChild(npcBagArea);
        for (int row = 0; row < 3; row++) {
            npcBagArea.addChild(slotRow(npcBag, row * 9));
        }

        // 玩家背包: 27 格 (3 行 x 9)
        root.addChild(sectionLabel("玩家背包"));
        UIElement playerBag = new UIElement();
        playerBag.layout(l -> l.flexDirection(FlexDirection.COLUMN).gapAll(2));
        root.addChild(playerBag);
        for (int row = 0; row < 3; row++) {
            playerBag.addChild(slotRow(player.getInventory(), 9 + row * 9));
        }

        // 玩家快捷栏: 9 格
        root.addChild(slotRow(player.getInventory(), 0));

        // 关闭
        Button close = new Button();
        close.setText("关闭");
        close.layout(l -> l.width(56).height(18));
        close.setOnClick(e -> player.closeContainer());
        root.addChild(close);

        GuiTheme.apply(root);
        return ModularUI.of(UI.of(root, StylesheetManager.INSTANCE.getStylesheetSafe(StylesheetManager.GDP)), player);
    }

    // ------------------------------------------------------------------ 工厂

    /** 玩家级 UI 的 holder: 与 npc_GUI 相同模式, NPC 靠附件查。 */
    private static final class Holder implements PlayerUIMenuType.PlayerUIHolder {

        private final Player player;

        private Holder(Player player) {
            this.player = player;
        }

        @Override
        public ModularUI createUI(Player player) {
            return build(player);
        }

        @Override
        public boolean isStillValid(Player player) {
            NPC npc = find(player);
            return npc != null && npc.isAlive() && npc.distanceToSqr(player) < 64.0D * 64.0D;
        }
    }
}
