package com.simulationtown.GUI;

import com.buildlib.api.BuildLibApi;
import com.lowdragmc.lowdraglib2.gui.factory.BlockUIMenuType;
import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.DataBindingBuilder;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import com.simulationtown.Agriculture.agriculture_block_entity;
import com.simulationtown.industry.industry_block_entity;
import com.simulationtown.tool.tool_;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 工作范围设置的二级界面: building_ui 点「设置工作范围」跳到这里 (工业/农业管理方块).
 *
 * <p>流程: 点「开始选区」→ 界面自动关闭, 玩家在世界里 左键=第一个点 / 右键=第二个点
 * ({@link tool_} 的选区模式拦截, 聊天栏实时提示) → 选完重新打开本界面点「保存」,
 * 服务端读 {@link tool_#pos1}/{@link tool_#pos2} 写进管理方块的 work_pos,
 * NPC 的工作范围就是这两点围出的长方体.</p>
 *
 * <p>会话来自 {@link #SESSIONS} (服务端, 点入口按钮时写入管理方块坐标)。</p>
 */
@EventBusSubscriber(modid = "simulation_town", bus = EventBusSubscriber.Bus.MOD)
public class work_range_ui {

    public static final ResourceLocation UI_ID =
            ResourceLocation.fromNamespaceAndPath("simulation_town", "work_range");

    /** 会话: playerUuid → 管理方块坐标 (building_ui 入口按钮写入) */
    public static final Map<UUID, BlockPos> SESSIONS = new ConcurrentHashMap<>();
    /** 操作反馈 (界面底部一行): playerUuid → 文本 */
    private static final Map<UUID, Component> FEEDBACK = new ConcurrentHashMap<>();

    @SubscribeEvent
    public static void onCommonSetup(FMLCommonSetupEvent event) {
        PlayerUIMenuType.register(UI_ID, Holder::new);
    }

    /** building_ui 调: 记下管理方块坐标并打开本界面 */
    public static void open(ServerPlayer sp, BlockPos managerPos) {
        SESSIONS.put(sp.getUUID(), managerPos);
        FEEDBACK.remove(sp.getUUID());
        PlayerUIMenuType.openUI(sp, UI_ID);
    }

    // ==================== 数据读写 (全部服务端) ====================

    /** 当前管理方块里存的两点 (没会话/方块没了/没设置过 → null) */
    private static BlockPos[] currentPoints(Player player) {
        BlockPos pos = SESSIONS.get(player.getUUID());
        if (pos == null) return new BlockPos[2];
        BlockEntity be = player.level().getBlockEntity(pos);
        if (be instanceof industry_block_entity i) {
            return new BlockPos[]{i.get_i_work_pos_first(), i.get_i_work_pos_end()};
        }
        if (be instanceof agriculture_block_entity a) {
            return new BlockPos[]{a.get_a_work_pos_first(), a.get_a_work_pos_end()};
        }
        return new BlockPos[2];
    }

    /** 写两点进管理方块 (p1/p2 传 null = 清除); 不是工业/农业方块返回 false */
    private static boolean writePoints(ServerLevel level, BlockPos pos, BlockPos p1, BlockPos p2) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be instanceof industry_block_entity i) {
            i.set_i_work_pos_first(p1);
            i.set_i_work_pos_end(p2);
            return true;
        }
        if (be instanceof agriculture_block_entity a) {
            a.set_a_work_pos_first(p1);
            a.set_a_work_pos_end(p2);
            return true;
        }
        return false;
    }

    /** 写一条操作反馈 (界面底部一行, S2C 推给客户端) */
    private static void feedback(Player player, Component msg) {
        FEEDBACK.put(player.getUUID(), msg);
    }

    // ==================== 界面 ====================

    private static ModularUI build(Player player) {
        UIElement root = new UIElement();
        root.addClass("panel_bg");
        root.layout(l -> l.flexDirection(FlexDirection.COLUMN)
                .width(232).height(126).paddingAll(8).gapAll(3));

        // 标题
        Label title = new Label();
        title.layout(l -> l.height(14));
        title.bind(DataBindingBuilder.componentS2C(() ->
                Component.literal("设置工作范围")).build());
        root.addChild(title);

        // 当前已存的范围 (S2C: 客户端 BE 是空的, 由服务端算好推过来)
        Label status = new Label();
        status.layout(l -> l.height(11));
        status.bind(DataBindingBuilder.componentS2C(() -> {
            // 选区暂存两点齐了但还没保存 → 优先提示这一状态
            UUID id = player.getUUID();
            if (tool_.pos1.containsKey(id) && tool_.pos2.containsKey(id)) {
                return Component.literal("已选好两点，点「保存」生效").withStyle(ChatFormatting.YELLOW);
            }
            BlockPos[] pts = currentPoints(player);
            if (pts[0] == null || pts[1] == null) {
                return Component.literal("当前范围：未设置").withStyle(ChatFormatting.GRAY);
            }
            return Component.literal("当前范围：" + pts[0].toShortString()
                    + " ~ " + pts[1].toShortString());
        }).build());
        root.addChild(status);

        // 隐藏标签: 服务端把已存两点拼成 "x1,y1,z1,x2,y2,z2" 推过来, 「显示范围」按钮客户端解析
        Label hidden = new Label();
        hidden.setVisible(false);
        hidden.bind(DataBindingBuilder.componentS2C(() -> {
            BlockPos[] pts = currentPoints(player);
            if (pts[0] == null || pts[1] == null) return Component.literal("");
            return Component.literal(pts[0].getX() + "," + pts[0].getY() + "," + pts[0].getZ() + ","
                    + pts[1].getX() + "," + pts[1].getY() + "," + pts[1].getZ());
        }).build());
        root.addChild(hidden);

        // 选区按钮行: 进入 tool_ 的选区模式, 自动关界面让玩家回世界点两个角
        UIElement selectRow = new UIElement();
        selectRow.layout(l -> l.flexDirection(FlexDirection.ROW).height(18));
        root.addChild(selectRow);

        Button btnSelect = new Button();
        btnSelect.setText("开始选区");
        btnSelect.layout(l -> l.width(232 - 16).height(18));
        btnSelect.setOnServerClick(e -> {
            if (!(player instanceof ServerPlayer sp)) return;
            tool_.start_xuanqu(sp.getUUID());
            FEEDBACK.remove(sp.getUUID());
            sp.displayClientMessage(Component.literal(
                    "已进入选区模式：左键 = 第一个点，右键 = 第二个点；选完重新打开本界面点「保存」")
                    .withStyle(ChatFormatting.GREEN), false);
            sp.closeContainer();   // 界面开着点不了方块, 直接帮玩家关掉
        });
        selectRow.addChild(btnSelect);

        // 提示: 选区流程
        Label hint = new Label();
        hint.layout(l -> l.height(11));
        hint.bind(DataBindingBuilder.componentS2C(() -> Component.literal(
                "左键选第一个点，右键选第二个点，选完回来点保存")
                .withStyle(ChatFormatting.GRAY)).build());
        root.addChild(hint);

        // 操作反馈
        Label feedback = new Label();
        feedback.layout(l -> l.height(11));
        feedback.bind(DataBindingBuilder.componentS2C(() -> FEEDBACK.containsKey(player.getUUID())
                ? FEEDBACK.get(player.getUUID())
                : Component.literal("")).build());
        root.addChild(feedback);

        // 页脚: 保存 / 显示 / 清除 / 返回
        UIElement footer = new UIElement();
        footer.layout(l -> l.flexDirection(FlexDirection.ROW).height(18).gapAll(4));
        root.addChild(footer);

        Button btnSave = new Button();
        btnSave.setText("保存");
        btnSave.layout(l -> l.width(50).height(18));
        btnSave.setOnServerClick(e -> {
            if (!(player instanceof ServerPlayer sp)) return;
            UUID id = sp.getUUID();
            BlockPos pos = SESSIONS.get(id);
            if (pos == null || !(sp.level() instanceof ServerLevel level)) {
                feedback(sp, Component.literal("没有待设置的建筑，从建筑界面重新进入")
                        .withStyle(ChatFormatting.RED));
                return;
            }
            // 选区优先: tool_ 的暂存两点齐了就直接写进管理方块 (set_pos 内部自带防护并清理)
            boolean has1 = tool_.pos1.containsKey(id), has2 = tool_.pos2.containsKey(id);
            if (!has1 && !has2) {
                feedback(sp, Component.literal("还没选区：点「开始选区」，左键/右键各选一个角")
                        .withStyle(ChatFormatting.RED));
                return;
            }
            if (!has1 || !has2) {
                feedback(sp, Component.literal("还差一个点：点「开始选区」重新选")
                        .withStyle(ChatFormatting.RED));
                return;
            }
            tool_.set_pos(level, pos, id, sp);
            feedback(sp, Component.literal("已保存").withStyle(ChatFormatting.GREEN));
        });
        footer.addChild(btnSave);

        Button btnShow = new Button();
        btnShow.setText("显示范围");
        btnShow.layout(l -> l.width(62).height(18));
        // 纯客户端动作 (画线框), 所以 setOnClick: 读 S2C 推过来的隐藏标签
        btnShow.setOnClick(e -> {
            String s = hidden.getText().getString();
            if (s.isEmpty()) return;
            String[] p = s.split(",");
            if (p.length != 6) return;
            int[] c = new int[6];
            for (int i = 0; i < 6; i++) {
                try {
                    c[i] = Integer.parseInt(p[i].trim());
                } catch (NumberFormatException ex) {
                    return;
                }
            }
            BoundingBox box = new BoundingBox(
                    Math.min(c[0], c[3]), Math.min(c[1], c[4]), Math.min(c[2], c[5]),
                    Math.max(c[0], c[3]), Math.max(c[1], c[4]), Math.max(c[2], c[5]));
            BuildLibApi.showBuildingBounds(box, 10);
        });
        footer.addChild(btnShow);

        Button btnClear = new Button();
        btnClear.setText("清除");
        btnClear.layout(l -> l.width(50).height(18));
        btnClear.setOnServerClick(e -> {
            if (!(player instanceof ServerPlayer sp)) return;
            BlockPos pos = SESSIONS.get(sp.getUUID());
            if (pos == null || !(sp.level() instanceof ServerLevel level)) return;
            if (writePoints(level, pos, null, null)) {
                FEEDBACK.remove(sp.getUUID());
            } else {
                feedback(sp, Component.literal("管理方块不见了")
                        .withStyle(ChatFormatting.RED));
            }
        });
        footer.addChild(btnClear);

        Button btnBack = new Button();
        btnBack.setText("返回");
        btnBack.layout(l -> l.width(44).height(18));
        btnBack.setOnServerClick(e -> {
            if (!(player instanceof ServerPlayer sp)) return;
            BlockPos pos = SESSIONS.get(sp.getUUID());
            if (pos != null) {
                BlockUIMenuType.openUI(sp, pos);   // 回建筑界面 (上一级)
            } else {
                player.closeContainer();
            }
        });
        footer.addChild(btnBack);

        GuiTheme.apply(root);
        return ModularUI.of(
                UI.of(root, StylesheetManager.INSTANCE.getStylesheetSafe(StylesheetManager.GDP)),
                player);
    }

    // ------------------------------------------------------------------ 工厂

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
            return true;   // 导航全靠按钮 (保存后手动「返回」)
        }
    }
}
