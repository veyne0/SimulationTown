package com.simulationtown.GUI;

import com.lowdragmc.lowdraglib2.gui.factory.BlockUIMenuType;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.DataBindingBuilder;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.BindableUIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import com.buildlib.api.BuildLibApi;
import com.simulationtown.buildlib.api.NpcBuildApi;
import com.simulationtown.NPC.NPC;
import com.simulationtown.SimulationTown;
import com.simulationtown.building.BuildingData;
import com.simulationtown.residence.residence_block_entity;
import com.simulationtown.industry.industry_block_entity;
import com.simulationtown.Agriculture.agriculture_block_entity;
import com.simulationtown.special.special_block_entity;
import com.simulationtown.towncenter.centerBlockEntity;
import com.simulationtown.tool.tool_;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 建筑本体的界面。四个分类共用这一份，只有标题不一样。 */
public final class building_ui {

    private building_ui() {
    }

    public static ModularUI create(BlockUIMenuType.BlockUIHolder holder, String categoryName) {
        // 服务端这一份有数据；客户端这份是空的（我们没写 getUpdateTag），
        // 所以所有文字都用 S2C 绑定，由服务端算好推过来。
        BlockEntity be = holder.player.level().getBlockEntity(holder.pos);
        final BuildingData data = be instanceof BuildingData d ? d : null;

        UIElement root = new UIElement();
        root.layout(l -> l.flexDirection(FlexDirection.COLUMN)
                .width(260).height(192).paddingAll(8).gapAll(5));
        root.addClass("panel_bg");

        Label title = new Label();
        title.bind(DataBindingBuilder.componentS2C(
                () -> Component.literal(categoryName + "建筑")).build());

        // 建筑名 (BE 的 building_id 字段, 建造完成事件绑定时写入; 拆除会清空)
        Label buildName = new Label();
        buildName.bind(DataBindingBuilder.componentS2C(() -> {
            if (data == null) return Component.literal("名称：--");
            String id = data.getBuildingId();
            return Component.literal("名称：" + (id == null || id.isEmpty() ? "未绑定蓝图" : shortName(id)));
        }).build());

        Label state = new Label();
        state.bind(DataBindingBuilder.componentS2C(() -> {
            if (data == null) return Component.literal("状态：--");
            return Component.literal(data.isBuildFinished() ? "状态：已完成" : "状态：建造中");
        }).build());

        Label completion = new Label();
        completion.bind(DataBindingBuilder.componentS2C(() -> {
            if (data == null) return Component.literal("完成度：--");
            double v = Math.max(0.0, Math.min(1.0, data.getCompletionLevel()));
            return Component.literal("完成度：" + Math.round(v * 100) + "%");
        }).build());

        Label builder = new Label();
        builder.bind(DataBindingBuilder.componentS2C(() -> {
            if (data == null) return Component.literal("建造者：--");
            String n = data.getBuilderName();
            return Component.literal("建造者：" + (n == null || n.isEmpty() ? "无" : n));
        }).build());

        Label employ = new Label();
        employ.bind(DataBindingBuilder.componentS2C(() -> {
            if (data == null) return Component.literal("雇佣：--");
            String n = data.getEmployNpc();
            return Component.literal("雇佣：" + (n == null || n.isEmpty() ? "无" : n));
        }).build());

        // 所属小镇: 管理方块存的 *_town_pos → 镇中心 BE 的 town_name (服务端解析推给客户端)
        Label town = new Label();
        town.bind(DataBindingBuilder.componentS2C(() -> {
            BlockPos tp = null;
            if (be instanceof agriculture_block_entity a) tp = a.a_town_pos;
            else if (be instanceof residence_block_entity r) tp = r.r_town_pos;
            else if (be instanceof industry_block_entity i) tp = i.i_town_pos;
            else if (be instanceof special_block_entity s) tp = s.s_town_pos;
            if (tp == null) return Component.literal("所属小镇：无");
            BlockEntity c = be.getLevel().getBlockEntity(tp);
            String name = c instanceof centerBlockEntity cb
                    && cb.town_name != null && !cb.town_name.isEmpty() ? cb.town_name : "未知";
            return Component.literal("所属小镇：" + name);
        }).build());

        // 住宅专属: 住户名 (服务端读 resident_name 推给客户端; 其他分类不绑定, 保持隐藏)
        Label resident = new Label();
        resident.setDisplay(false);   // 必须: setDisplay 才退出布局, setVisible 占位会叠空行把底行挤出去

        // 范围不能用普通字段读：building_box 只在服务端有，客户端这份 BE 是空的。
        // 和 catLabel 一样，塞进一个隐藏 Label，由服务端 supplier 拼成 "minX,minY,minZ,maxX,maxY,maxZ" 推过来。
        Label boxLabel = new Label();
        boxLabel.bind(DataBindingBuilder.componentS2C(() -> {
            if (data == null) return Component.literal("");
            BoundingBox b = data.getBuildingBounds();
            if (b == null) return Component.literal("");
            return Component.literal(b.minX() + "," + b.minY() + "," + b.minZ() + ","
                    + b.maxX() + "," + b.maxY() + "," + b.maxZ());
        }).build());
        boxLabel.setDisplay(false);

        // 显示范围：纯客户端（画线框），所以用 setOnClick
        Button btnShow = new Button();
        btnShow.setText("显示范围");
        btnShow.layout(l -> l.width(84).height(18));
        btnShow.setOnClick(e -> {
            String s = boxLabel.getText().getString();
            if (s.isEmpty()) return;
            String[] p = s.split(",");
            if (p.length != 6) return;
            BoundingBox box = new BoundingBox(
                    Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]),
                    Integer.parseInt(p[3]), Integer.parseInt(p[4]), Integer.parseInt(p[5]));
            BuildLibApi.showBuildingBounds(box, 10);
        });

        // 拆除：改世界 + 改数据，必须在服务端，所以用 setOnServerClick
        // 两段式确认: 第一遍只弹红色警告 (actionbar), 第二遍才真拆 (防手滑, 界面重开自动复位)
        final boolean[] demolishArmed = {false};
        Button btnDemolish = new Button();
        btnDemolish.setText("拆除");
        btnDemolish.layout(l -> l.width(60).height(18));
        btnDemolish.setOnServerClick(e -> {
            if (data == null || !(be.getLevel() instanceof ServerLevel level)) return;
            BoundingBox b = data.getBuildingBounds();
            if (b == null) return;              // 没绑定过的建筑没有范围，不拆
            if (!(holder.player instanceof ServerPlayer sp)) return;
            if (!demolishArmed[0]) {
                demolishArmed[0] = true;
                sp.displayClientMessage(Component.literal(
                        "⚠ 再点一次「拆除」确认！建筑本体和里面的物品都会消失").withStyle(ChatFormatting.RED), true);
                return;
            }
            demolishArmed[0] = false;
            BuildLibApi.demolishBuilding(level, b);
            // 从未完工线框登记表移除, 黄色施工线框随即消失
            com.simulationtown.buildlib.npc.NpcBuildTask.unbindOngoingBuilding(level, be.getBlockPos());
            // 方块被拆掉了，数据也得跟着归零，否则界面上还显示"已完成"
            data.setBuildingId("");
            data.save_building_Type("");        // 建筑类型一并清空, 防止下次绑定读到旧类型
            data.setBuildingBounds(null);
            data.setBuildFinished(false);
            data.setCompletion(0.0);
            // 建筑没了，建造者失业（清职业），拆了才能重新招人
            unemployBuilder(holder.player, level, data.getEmployNpc());
            writeEmploy(be, null);              // 雇佣/建造者也清掉
            // 住宅被拆: 入住者失去家 → 暂住镇中心 (qingli_NPC_home), 入住登记清掉
            if (be instanceof residence_block_entity r) {
                String res = r.get_resident_name();
                if (res != null && !res.isEmpty()) {
                    UUID resUuid = centerBlockEntity.get_all_NPC_uuid(holder.player, res);
                    if (resUuid != null && level.getEntity(resUuid) instanceof NPC resNpc) {
                        resNpc.qingli_NPC_home(holder.player);
                        holder.player.sendSystemMessage(Component.literal(
                                res + " 的家被拆了，暂时住镇中心").withStyle(ChatFormatting.YELLOW));
                    }
                    r.qingli_resident_name();
                }
            }
        });

        // 雇佣建造：打开二级选人界面（候选 = 玩家 ALL_NPC 名单里在场且空闲的 NPC）。
        // LDLib2 控件树两端各建一份、只同步数据绑定，名单没法直接渲染成动态列表，
        // 所以候选列表放在 npc_hire_ui 里用"固定槽位 + S2C 绑定"的方式展示。
        Button btnHire = new Button();
        btnHire.setText("雇佣建造");
        btnHire.layout(l -> l.width(72).height(18));
        btnHire.setOnServerClick(e -> {
            if (data == null || !(be.getLevel() instanceof ServerLevel level)
                    || !(holder.player instanceof ServerPlayer sp)) return;

            String employed = data.getEmployNpc();
            if (employed != null && !employed.isEmpty()) {
                sp.sendSystemMessage(Component.literal(
                        "这里已有 " + employed + " 在建").withStyle(ChatFormatting.YELLOW));
                return;
            }
            String id = data.getBuildingId();
            BoundingBox b = data.getBuildingBounds();
            if (id == null || id.isEmpty() || b == null) {
                sp.sendSystemMessage(Component.literal(
                        "还没绑定蓝图，先预览建造一次").withStyle(ChatFormatting.RED));
                return;
            }

            List<String> idle = idleNpcs(sp, level);
            if (idle.isEmpty()) {
                sp.sendSystemMessage(Component.literal(
                        "没有空闲的 NPC").withStyle(ChatFormatting.RED));
                return;
            }
            HIRE_SESSIONS.put(sp.getUUID(), new HireSession(be.getBlockPos(), idle, -1));
            com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType.openUI(sp, npc_hire_ui.UI_ID);
        });

        UIElement buttons = new UIElement();
        buttons.layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(6).height(18));
        buttons.addChildren(btnShow, btnDemolish);

        // 工业/农业专属: 工作范围显示 (放在雇佣字段下面)
        Label workRange = null;
        if ("工业".equals(categoryName) || "农业".equals(categoryName)) {
            workRange = new Label();
            workRange.bind(DataBindingBuilder.componentS2C(() -> {
                BlockPos a = null, b = null;
                if (be instanceof industry_block_entity i) {
                    a = i.get_i_work_pos_first();
                    b = i.get_i_work_pos_end();
                } else if (be instanceof agriculture_block_entity ag) {
                    a = ag.get_a_work_pos_first();
                    b = ag.get_a_work_pos_end();
                }
                if (a == null || b == null) {
                    return Component.literal("工作范围：未设置").withStyle(ChatFormatting.GRAY);
                }
                return Component.literal("工作范围：" + a.toShortString() + " ~ " + b.toShortString());
            }).build());
        }

        root.addChildren(title, buildName, state, completion, builder, employ, town);
        if (workRange != null) root.addChild(workRange);
        root.addChildren(resident, boxLabel);

        // 完工后才显示的区域: 显示范围/拆除行 + 分类专属按钮行.
        // 未完工时整个区域隐藏, 界面只留"雇佣建造" (显隐由 BuildFlag 值同步驱动).
        UIElement finishedArea = new UIElement();
        finishedArea.layout(l -> l.flexDirection(FlexDirection.COLUMN).gapAll(6));

        root.addChild(buttons);

        // 雇佣建造 (未完工时唯一显示的按钮; 完工后隐藏, 由 BuildFlag 切换)
        UIElement hireRow = new UIElement();
        hireRow.layout(l -> l.flexDirection(FlexDirection.ROW).height(18));
        hireRow.addChildren(btnHire);
        root.addChild(hireRow);

        root.addChild(finishedArea);

        // 特殊建筑专属: 雇佣店员 (杂货铺这类 SHOPER 建筑, 盖完/换人都能直接雇, 不用再走盖楼流程)
        if ("特殊".equals(categoryName)) {
            Button btnShopkeeper = new Button();
            btnShopkeeper.setText("雇佣店员");
            btnShopkeeper.layout(l -> l.width(84).height(18));
            btnShopkeeper.setOnServerClick(e -> {
                if (data == null || !(be.getLevel() instanceof ServerLevel level)
                        || !(holder.player instanceof ServerPlayer sp)) return;
                String id = data.getBuildingId();
                if (id == null || id.isEmpty()) {
                    sp.sendSystemMessage(Component.literal(
                            "还没绑定蓝图，先预览建造一次").withStyle(ChatFormatting.RED));
                    return;
                }
                if (!"SHOPER".equals(NpcBuildApi.jobFor(id))) {
                    sp.sendSystemMessage(Component.literal(
                            "这栋建筑没有店员岗位").withStyle(ChatFormatting.YELLOW));
                    return;
                }
                List<String> idle = idleNpcs(sp, level);
                if (idle.isEmpty()) {
                    sp.sendSystemMessage(Component.literal(
                            "没有空闲的 NPC").withStyle(ChatFormatting.RED));
                    return;
                }
                HIRE_SESSIONS.put(sp.getUUID(), new HireSession(be.getBlockPos(), idle, -1, true));
                com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType.openUI(sp, npc_hire_ui.UI_ID);
            });

            UIElement shopRow = new UIElement();
            shopRow.layout(l -> l.flexDirection(FlexDirection.ROW).height(18).gapAll(6));
            shopRow.addChildren(btnShopkeeper, fireButton(holder, be, data));
            finishedArea.addChild(shopRow);
        }

        // 住宅专属: 住户显示 + 分配住宅 (把无家/暂住镇中心的 NPC 安置进这栋空房)
        if ("住宅".equals(categoryName)) {
            ResButton btnHome = new ResButton();
            btnHome.setText("分配住宅");
            btnHome.layout(l -> l.width(84).height(18));
            btnHome.setOnServerClick(e -> {
                if (data == null || !(be.getLevel() instanceof ServerLevel level)
                        || !(holder.player instanceof ServerPlayer sp)) return;
                List<String> candidates = homelessNpcs(sp, level);
                if (candidates.isEmpty()) {
                    sp.sendSystemMessage(Component.literal(
                            "没有无家可归的 NPC").withStyle(ChatFormatting.YELLOW));
                    return;
                }
                HIRE_SESSIONS.put(sp.getUUID(),
                        new HireSession(be.getBlockPos(), candidates, -1, false, true));
                com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType.openUI(sp, npc_hire_ui.UI_ID);
            });

            // 住户行: 有没有人住一眼可见
            resident.bind(DataBindingBuilder.componentS2C(() -> {
                if (!(be instanceof residence_block_entity r)) return Component.literal("住户：--");
                String n = r.get_resident_name();
                return Component.literal("住户：" + (n == null || n.isEmpty() ? "空" : n));
            }).build());
            resident.setDisplay(true);

            // 有人住 → 锁「分配住宅」(有人住状态下按钮文案换成"已有人住", 点击被吞掉)
            Label resFlag = new Label();
            resFlag.setDisplay(false);
            resFlag.bind(DataBindingBuilder.componentS2C(() -> {
                boolean occupied = be instanceof residence_block_entity r
                        && r.get_resident_name() != null && !r.get_resident_name().isEmpty();
                return Component.literal(occupied ? "1" : "0");
            }).onRemoteSyncReceived(c -> {
                boolean occupied = "1".equals(c.getString());
                btnHome.locked = occupied;
                btnHome.setText(occupied ? "已有人住" : "分配住宅");
            }).build());

            UIElement homeRow = new UIElement();
            homeRow.layout(l -> l.flexDirection(FlexDirection.ROW).height(18));
            homeRow.addChildren(btnHome);
            finishedArea.addChild(homeRow);
            root.addChild(resFlag);
        }

        // 工业/农业专属: 设置工作范围 + 雇佣工人 (建造工与工人分离, 盖完后单独上岗)
        if ("工业".equals(categoryName) || "农业".equals(categoryName)) {
            Button btnWork = new Button();
            btnWork.setText("设置工作范围");
            btnWork.layout(l -> l.width(84).height(18));
            btnWork.setOnServerClick(e -> {
                if (!(holder.player instanceof ServerPlayer sp)) return;
                // 直达选区: 关界面进世界选点, ALT 确认保存 (不再有单独的设置界面)
                tool_.start_xuanqu(sp, be.getBlockPos());
                sp.displayClientMessage(Component.literal(
                        "已进入选区模式：左键 = 第一个点，右键 = 第二个点（可对空气点击）；选完按 ALT 保存")
                        .withStyle(ChatFormatting.GREEN), false);
                sp.closeContainer();
            });

            Button btnWorker = new Button();
            btnWorker.setText("雇佣工人");
            btnWorker.layout(l -> l.width(72).height(18));
            btnWorker.setOnServerClick(e -> {
                if (data == null || !(be.getLevel() instanceof ServerLevel level)
                        || !(holder.player instanceof ServerPlayer sp)) return;
                String id = data.getBuildingId();
                if (id == null || id.isEmpty()) {
                    sp.sendSystemMessage(Component.literal(
                            "还没绑定蓝图，先预览建造一次").withStyle(ChatFormatting.RED));
                    return;
                }
                if (!data.isBuildFinished()) {
                    sp.sendSystemMessage(Component.literal(
                            "还没盖好，完工后再雇工人").withStyle(ChatFormatting.YELLOW));
                    return;
                }
                List<String> idle = idleNpcs(sp, level);
                if (idle.isEmpty()) {
                    sp.sendSystemMessage(Component.literal(
                            "没有空闲的 NPC").withStyle(ChatFormatting.RED));
                    return;
                }
                HIRE_SESSIONS.put(sp.getUUID(),
                        new HireSession(be.getBlockPos(), idle, -1, false, false, true));
                com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType.openUI(sp, npc_hire_ui.UI_ID);
            });

            UIElement workRow = new UIElement();
            workRow.layout(l -> l.flexDirection(FlexDirection.ROW).height(18).gapAll(6));
            workRow.addChildren(btnWork, btnWorker, fireButton(holder, be, data));
            finishedArea.addChild(workRow);
        }

        // 餐厅专属: building_Type == "餐厅" 时显示, 点击把管理方块自己的坐标登记为餐厅位置
        Button btnRestaurant = new Button();
        btnRestaurant.setText("设置为餐厅");
        btnRestaurant.layout(l -> l.width(84).height(18));
        btnRestaurant.setOnServerClick(e -> {
            if (!(holder.player instanceof ServerPlayer sp)) return;
            BlockPos townOf = be instanceof agriculture_block_entity a ? a.a_town_pos
                    : be instanceof residence_block_entity r ? r.r_town_pos
                    : be instanceof industry_block_entity i ? i.i_town_pos
                    : be instanceof special_block_entity s ? s.s_town_pos : null;
            if (townOf == null || !(sp.level().getBlockEntity(townOf) instanceof centerBlockEntity ce)) {
                sp.displayClientMessage(Component.literal("这个管理方块还没绑定小镇")
                        .withStyle(ChatFormatting.RED), false);
                return;
            }
            ce.Restaurant_pos = be.getBlockPos().immutable();
            ce.setChanged();
            sp.displayClientMessage(Component.literal(
                    "已把该管理方块的坐标设为餐厅位置，NPC 饿了会来这里吃饭")
                    .withStyle(ChatFormatting.GREEN), false);
        });
        Label restFlag = new Label();
        restFlag.setVisible(false);
        restFlag.bind(DataBindingBuilder.componentS2C(() -> {
            // 4 类管理方块的类型字段名不同, 逐个读 (public 字段)
            String btype = be instanceof agriculture_block_entity a ? a.a_building_Type
                    : be instanceof residence_block_entity r ? r.r_building_Type
                    : be instanceof industry_block_entity i ? i.i_building_Type
                    : be instanceof special_block_entity s ? s.s_building_Type : null;
            if (!"餐厅".equals(btype)) return Component.literal("0");
            BlockPos townOf = be instanceof agriculture_block_entity a ? a.a_town_pos
                    : be instanceof residence_block_entity r ? r.r_town_pos
                    : be instanceof industry_block_entity i ? i.i_town_pos
                    : be instanceof special_block_entity s ? s.s_town_pos : null;
            BlockEntity tb = (townOf == null || be.getLevel() == null) ? null
                    : be.getLevel().getBlockEntity(townOf);
            boolean set = tb instanceof centerBlockEntity ce
                    && ce.Restaurant_pos != null && ce.Restaurant_pos.equals(be.getBlockPos());
            return Component.literal(set ? "2" : "1");
        }).onRemoteSyncReceived(c -> {
            String v = c.getString();
            btnRestaurant.setDisplay(!"0".equals(v));
            btnRestaurant.setText("2".equals(v) ? "餐厅位置已设置" : "设置为餐厅");
        }).build());
        UIElement restRow = new UIElement();
        restRow.layout(l -> l.flexDirection(FlexDirection.ROW).height(18));
        restRow.addChildren(btnRestaurant);
        finishedArea.addChild(restRow);
        root.addChild(restFlag);

        // ==================== 完工状态 → 显隐切换 ====================
        // 客户端 BE 的建筑数据没有同步通道 (控件树两端各自 build), 显隐不能在 create() 里写死;
        // 走值同步: 服务端把 isBuildFinished 交给 BuildFlag, 客户端收到后切换.
        // 打开瞬间先用客户端本地状态猜初始显隐 (一般正确; 过期时服务端首个同步包纠正).
        boolean finishedGuess = data != null && data.isBuildFinished();
        buttons.setDisplay(finishedGuess);
        hireRow.setDisplay(!finishedGuess);
        finishedArea.setDisplay(finishedGuess);

        BuildFlag buildFlag = new BuildFlag();
        buildFlag.setDisplay(false);
        buildFlag.bind(DataBindingBuilder.boolS2C(() ->
                data != null && data.isBuildFinished())
            .onRemoteSyncReceived(v -> {
                buttons.setDisplay(v);
                hireRow.setDisplay(!v);
                finishedArea.setDisplay(v);
            })
            .build());
        root.addChild(buildFlag);

        GuiTheme.apply(root);
        return ModularUI.of(
                UI.of(root, StylesheetManager.INSTANCE.getStylesheetSafe(StylesheetManager.GDP)),
                holder.player);
    }

    /**
     * 布尔值同步载体: 服务端把 isBuildFinished 同步给客户端 (onRemoteSyncReceived 钩子切显隐).
     * 自身不可见也不渲染, 只是让 boolS2C 绑定有地方挂 (SyncValue 必须寄宿在一个元素上才进同步管线).
     */
    private static final class BuildFlag extends BindableUIElement<Boolean> {
        private Boolean value;

        @Override
        public Boolean getValue() {
            return value;
        }

        @Override
        public BindableUIElement<Boolean> setValue(Boolean v, boolean notify) {
            value = v;
            if (notify) notifyListeners();
            return this;
        }
    }

    /**
     * 可锁定按钮: LDLib2 的 Button 没有禁用态 (State 只有 DEFAULT/HOVERED/PRESSED),
     * 覆写 onMouseDown 在 locked 时把点击吞掉. 住宅已有人住时锁「分配住宅」.
     */
    private static final class ResButton extends Button {
        boolean locked;

        @Override
        protected void onMouseDown(com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent e) {
            if (locked) return;
            super.onMouseDown(e);
        }
    }

    /**
     * 选人会话（按玩家记）：buildingPos = 要雇人的建筑；candidates = 空闲 NPC 名单；
     * selected = 当前选中的候选下标（-1 = 还没选）；
     * shopMode = true 是雇店员（不上岗盖楼）；homeMode = true 是分配住宅（选谁搬进来）；
     * workerMode = true 是雇工人（工业/农业上岗, 设职业 + 绑管理方块）。
     */
    public record HireSession(BlockPos buildingPos, List<String> candidates, int selected,
                              boolean shopMode, boolean homeMode, boolean workerMode) {
        /** 盖楼雇佣（旧签名, 其余模式 = false） */
        public HireSession(BlockPos buildingPos, List<String> candidates, int selected) {
            this(buildingPos, candidates, selected, false, false, false);
        }

        /** 雇店员（旧签名, homeMode = false） */
        public HireSession(BlockPos buildingPos, List<String> candidates, int selected, boolean shopMode) {
            this(buildingPos, candidates, selected, shopMode, false, false);
        }

        /** 盖楼雇佣/分配住宅（旧签名） */
        public HireSession(BlockPos buildingPos, List<String> candidates, int selected,
                           boolean shopMode, boolean homeMode) {
            this(buildingPos, candidates, selected, shopMode, homeMode, false);
        }
    }

    public static final Map<UUID, HireSession> HIRE_SESSIONS = new HashMap<>();

    /** 玩家名单里"在场且空闲"的 NPC 名单（按名单顺序）：没在盖楼 + 没有任何职业才算空闲。 */
    public static List<String> idleNpcs(ServerPlayer sp, ServerLevel level) {
        List<String> out = new ArrayList<>();
        List<String> names = centerBlockEntity.get_all_NPC_name(sp);
        if (names == null) return out;
        for (String n : names) {
            UUID uuid = centerBlockEntity.get_all_NPC_uuid(sp, n);
            if (uuid == null) continue;
            if (level.getEntity(uuid) instanceof NPC npc
                    && NpcBuildApi.progress(npc) < 0
                    && (npc.job == null || npc.job.isEmpty())) {
                out.add(n);
            }
        }
        return out;
    }

    /** 有职业的 NPC 不能被雇佣（建造/工人/店员都一样），返回提示文案；无职业返回 null。 */
    private static String jobBlockReason(NPC npc) {
        if (npc.job != null && !npc.job.isEmpty()) {
            return "「" + npc.getName().getString() + "」已经有职业（" + npc.job + "），先解雇他才能改雇";
        }
        return null;
    }

    /** 玩家名单里无家可归的 NPC：NPC_home 为空，或暂住镇中心（家被拆后的安置点）。 */
    public static List<String> homelessNpcs(ServerPlayer sp, ServerLevel level) {
        List<String> out = new ArrayList<>();
        BlockPos tc = sp.getExistingDataOrNull(SimulationTown.TOWN_CENTER);
        List<String> names = centerBlockEntity.get_all_NPC_name(sp);
        if (names == null) return out;
        for (String n : names) {
            UUID uuid = centerBlockEntity.get_all_NPC_uuid(sp, n);
            if (uuid != null && level.getEntity(uuid) instanceof NPC npc) {
                BlockPos h = npc.NPC_home;
                if (h == null || h.equals(tc)) {
                    out.add(n);
                }
            }
        }
        return out;
    }

    /**
     * 分配住宅：把选中的 NPC 安置进这栋住宅（NPC_home = 住宅坐标，r_resident 登记）。
     * 登记的入住者还活着就拒绝；只剩名字（NPC 已死/失踪）自动清退再分配。
     * 失败返回 false（会话保留，可换人再确认），成功后调用方清会话。
     */
    public static boolean assignHome(ServerPlayer sp, ServerLevel level, BlockEntity be, String name) {
        if (!(be instanceof residence_block_entity r)) return false;
        // 旧入住者还活着 → 不许换人; 只剩登记名字 → 自动清退
        String old = r.get_resident_name();
        if (!old.isEmpty()) {
            UUID oldUuid = centerBlockEntity.get_all_NPC_uuid(sp, old);
            if (oldUuid != null && level.getEntity(oldUuid) instanceof NPC) {
                sp.sendSystemMessage(Component.literal(
                        "这里已有 " + old + " 住着，换人得先清退").withStyle(ChatFormatting.YELLOW));
                return false;
            }
            r.qingli_resident_name();
            sp.sendSystemMessage(Component.literal(
                    old + " 的入住登记已失效，自动清退").withStyle(ChatFormatting.YELLOW));
        }
        UUID uuid = centerBlockEntity.get_all_NPC_uuid(sp, name);
        if (uuid == null || !(level.getEntity(uuid) instanceof NPC npc)) {
            sp.sendSystemMessage(Component.literal(
                    "「" + name + "」不在场，换一个吧").withStyle(ChatFormatting.RED));
            return false;
        }
        npc.NPC_home = r.getBlockPos().immutable();
        r.set_resident_name(npc.getName().getString());
        sp.sendSystemMessage(Component.literal(
                npc.getName().getString() + " 搬进了这里").withStyle(ChatFormatting.GREEN));
        return true;
    }

    /** 把名字对应的 NPC 指派给这座建筑（owner = 当前玩家，缺料提示发给他）。失败返回 false。 */
    public static boolean hire(ServerPlayer sp, ServerLevel level, BlockEntity be,
                               BuildingData data, String name) {
        UUID uuid = centerBlockEntity.get_all_NPC_uuid(sp, name);
        if (uuid == null || !(level.getEntity(uuid) instanceof NPC npc)
                || NpcBuildApi.progress(npc) >= 0) {
            sp.sendSystemMessage(Component.literal(
                    "「" + name + "」正忙，换一个吧").withStyle(ChatFormatting.RED));
            return false;
        }
        String jobBlock = jobBlockReason(npc);
        if (jobBlock != null) {
            sp.sendSystemMessage(Component.literal(jobBlock).withStyle(ChatFormatting.RED));
            return false;
        }
        // 建造资金在"预览点建造"那一步已经付过 (BuildStructurePayload 校验+扣钱), 这里不再收费
        if (NpcBuildApi.startBuild(npc, data, level, sp.getUUID()) == null) {
            sp.sendSystemMessage(Component.literal(
                    "指派失败，看下日志").withStyle(ChatFormatting.RED));
            return false;
        }
        HIRE_SESSIONS.remove(sp.getUUID());   // 成功才清会话
        writeEmploy(be, npc.getName().getString());   // 只记"在建者" (UI 显示 + 防重复雇)
        // 注意: 建造工只负责盖楼 — 不设职业、不绑商店货架、不绑管理方块。
        // 工人/店员在盖完后用「雇佣工人」/「雇佣店员」单独上岗 (hireWorker / hireShopkeeper)
        sp.sendSystemMessage(Component.literal(
                name + " 开始建造 " + shortName(data.getBuildingId()))
                .withStyle(ChatFormatting.GREEN));
        return true;
    }

    /** 建筑显示名: "residence/测试住宅" → "测试住宅" */
    public static String shortName(String buildingId) {
        if (buildingId == null) return "";
        int slash = buildingId.indexOf('/');
        return slash < 0 ? buildingId : buildingId.substring(slash + 1);
    }

    /**
     * 特殊建筑雇店员: 不开建造任务, 选中即上岗 SHOPER 并绑定货架 (shopBuildingId).
     * 原店员还在岗就让他退职 (清职业+解绑商店), 雇佣栏换成新人; 建造者栏不动.
     * 失败返回 false (会话保留, 可换人再确认), 成功后调用方清会话.
     */
    public static boolean hireShopkeeper(ServerPlayer sp, ServerLevel level, BlockEntity be,
                                         BuildingData data, String name) {
        UUID uuid = centerBlockEntity.get_all_NPC_uuid(sp, name);
        if (uuid == null || !(level.getEntity(uuid) instanceof NPC npc)) {
            sp.sendSystemMessage(Component.literal(
                    "「" + name + "」不在场，换一个吧").withStyle(ChatFormatting.RED));
            return false;
        }
        if (NpcBuildApi.progress(npc) >= 0) {
            sp.sendSystemMessage(Component.literal(
                    "「" + name + "」正忙着盖楼，换一个吧").withStyle(ChatFormatting.RED));
            return false;
        }
        String shopBlock = jobBlockReason(npc);
        if (shopBlock != null) {
            sp.sendSystemMessage(Component.literal(shopBlock).withStyle(ChatFormatting.RED));
            return false;
        }
        String id = data.getBuildingId();
        // 店员上岗前提: 建筑已盖完 (否则商店还没影子就能买东西)
        if (!data.isBuildFinished()) {
            sp.sendSystemMessage(Component.literal(
                    "还没盖好，完工后再雇店员").withStyle(ChatFormatting.YELLOW));
            return false;
        }
        // 原店员退职 (换成别的 NPC 时)
        String old = data.getEmployNpc();
        if (old != null && !old.isEmpty() && !old.equals(name)) {
            UUID oldUuid = centerBlockEntity.get_all_NPC_uuid(sp, old);
            if (oldUuid != null && level.getEntity(oldUuid) instanceof NPC oldNpc) {
                oldNpc.unemploy_NPC();
                oldNpc.shopBuildingId = null;
                oldNpc.set_npc_state("空闲");   // 卸任回空闲
            }
            sp.sendSystemMessage(Component.literal(
                    old + " 卸任店员").withStyle(ChatFormatting.YELLOW));
        }
        // 新店员上岗
        npc.set_job("SHOPER");
        npc.set_guanliblock_pos(be.getBlockPos());   // 绑管理方块: shopper_goal 白天待在商店全靠它找位置
        npc.shopBuildingId = id;   // 右键他进这家店的货架
        npc.set_npc_state("工作中");   // 头顶状态 (建造工的"建造中"由 NpcBuildTask 管, 不在这)
        writeEmploy(be, name, false);   // 只写雇佣栏, 建造者栏保持原来的
        sp.sendSystemMessage(Component.literal(
                name + " 成为 " + shortName(id) + " 的店员").withStyle(ChatFormatting.GREEN));
        return true;
    }

    /**
     * 雇佣工人 (工业/农业): 盖完的建筑单独招人上岗 — 建造工与工人完全分离.
     * 上岗 = 设职业 (伴生 json {"job":...}) + 绑定管理方块 (guanliblock_pos),
     * goal 实时从 BE 读工作范围; 原工人还在岗就让他退职. 失败返回 false.
     */
    public static boolean hireWorker(ServerPlayer sp, ServerLevel level, BlockEntity be,
                                     BuildingData data, String name) {
        UUID uuid = centerBlockEntity.get_all_NPC_uuid(sp, name);
        if (uuid == null || !(level.getEntity(uuid) instanceof NPC npc)) {
            sp.sendSystemMessage(Component.literal(
                    "「" + name + "」不在场，换一个吧").withStyle(ChatFormatting.RED));
            return false;
        }
        if (NpcBuildApi.progress(npc) >= 0) {
            sp.sendSystemMessage(Component.literal(
                    "「" + name + "」正忙着盖楼，换一个吧").withStyle(ChatFormatting.RED));
            return false;
        }
        String workerBlock = jobBlockReason(npc);
        if (workerBlock != null) {
            sp.sendSystemMessage(Component.literal(workerBlock).withStyle(ChatFormatting.RED));
            return false;
        }
        String id = data.getBuildingId();
        if (!data.isBuildFinished()) {
            sp.sendSystemMessage(Component.literal(
                    "还没盖好，完工后再雇工人").withStyle(ChatFormatting.YELLOW));
            return false;
        }
        String job = NpcBuildApi.jobFor(id);
        if (job == null || job.isEmpty()) {
            sp.sendSystemMessage(Component.literal(
                    "这栋建筑没有工人岗位（伴生 json 缺 job 字段）").withStyle(ChatFormatting.YELLOW));
            return false;
        }
        // 原工人退职 (换成别的 NPC 时): 清职业 + 解绑, 让 goal 不再认他
        String old = data.getEmployNpc();
        if (old != null && !old.isEmpty() && !old.equals(name)) {
            UUID oldUuid = centerBlockEntity.get_all_NPC_uuid(sp, old);
            if (oldUuid != null && level.getEntity(oldUuid) instanceof NPC oldNpc) {
                oldNpc.unemploy_NPC();
                oldNpc.shopBuildingId = null;
                oldNpc.set_npc_state("空闲");   // 卸任回空闲
            }
            sp.sendSystemMessage(Component.literal(
                    old + " 卸任").withStyle(ChatFormatting.YELLOW));
        }
        // 上岗: 职业 + 管理方块绑定 (工作范围存 BE, goal 实时读)
        npc.set_job(job);
        if (be instanceof industry_block_entity || be instanceof agriculture_block_entity) {
            npc.set_guanliblock_pos(be.getBlockPos());
        }
        npc.set_npc_state("工作中");   // 头顶状态 (建造工的"建造中"由 NpcBuildTask 管, 不在这)
        writeEmploy(be, name, false);   // 只写雇佣栏, 建造者栏保持原来的
        sp.sendSystemMessage(Component.literal(
                name + " 成为 " + shortName(id) + " 的 " + job).withStyle(ChatFormatting.GREEN));
        return true;
    }

    /**
     * 「解雇」按钮: 让当前在岗者 (工人/店员/建造中) 退职 —
     * 清职业 + 管理方块绑定 + 商店货架绑定 + 建筑雇佣登记;
     * 建造中途解雇连 NpcBuildTask 一起取消, 盖到一半的楼可以重新雇人接着盖.
     * 登记的名字找不到对应 NPC (离线/已除名) 时只清登记.
     */
    private static Button fireButton(BlockUIMenuType.BlockUIHolder holder,
                                     BlockEntity be, BuildingData data) {
        Button btn = new Button();
        btn.setText("解雇");
        btn.layout(l -> l.width(60).height(18));
        btn.setOnServerClick(e -> {
            if (data == null || !(be.getLevel() instanceof ServerLevel level)
                    || !(holder.player instanceof ServerPlayer sp)) return;
            String name = data.getEmployNpc();
            if (name == null || name.isEmpty()) {
                sp.sendSystemMessage(Component.literal(
                        "这里没有人上岗").withStyle(ChatFormatting.YELLOW));
                return;
            }
            UUID uuid = centerBlockEntity.get_all_NPC_uuid(sp, name);
            if (uuid != null && level.getEntity(uuid) instanceof NPC npc) {
                NpcBuildApi.stopBuild(npc);        // 建造任务 (没有任务时静默)
                npc.unemploy_NPC();                // 清职业 (临时 Builder/工人职业一并清)
                npc.qingli_guanliblock_pos();      // 清管理方块绑定 (工作范围不再认他)
                npc.shopBuildingId = null;         // 清商店货架绑定
                npc.set_npc_state("空闲");          // 头顶状态回空闲 (建造工由 stopBuild 清成空闲, 这里再兜底一次)
            }
            writeEmploy(be, null, false);          // 只清雇佣栏; 建造者是历史记录, 不动
            sp.sendSystemMessage(Component.literal(
                    name + " 已解雇").withStyle(ChatFormatting.YELLOW));
        });
        return btn;
    }

    /** 拆除建筑时让建造者失业: 按名字找到 NPC 并清职业; 找不到（离线/已除名）就跳过。 */
    private static void unemployBuilder(Player player, ServerLevel level, String name) {
        if (name == null || name.isEmpty()) return;
        UUID uuid = centerBlockEntity.get_all_NPC_uuid(player, name);
        if (uuid != null && level.getEntity(uuid) instanceof NPC npc) {
            npc.unemploy_NPC();
        }
    }

    /**
     * 写雇佣/建造者名字（setEmployNpc 不在 BuildingData 接口上，按 4 个具体 BE 分发）。
     * name 传 null 清空。withBuilder = false 只写雇佣栏（雇店员时不动建造者栏）。
     * 匹配不上任何分类 BE 就什么都不写。
     */
    private static void writeEmploy(BlockEntity be, String name) {
        writeEmploy(be, name, true);
    }

    private static void writeEmploy(BlockEntity be, String name, boolean withBuilder) {
        if (be instanceof residence_block_entity r) {
            r.setEmployNpc(name);
            if (withBuilder) r.setBuilderName(name);
        } else if (be instanceof industry_block_entity i) {
            i.setEmployNpc(name);
            if (withBuilder) i.setBuilderName(name);
        } else if (be instanceof agriculture_block_entity a) {
            a.setEmployNpc(name);
            if (withBuilder) a.setBuilderName(name);
        } else if (be instanceof special_block_entity s) {
            s.setEmployNpc(name);
            if (withBuilder) s.setBuilderName(name);
        }
    }
}
