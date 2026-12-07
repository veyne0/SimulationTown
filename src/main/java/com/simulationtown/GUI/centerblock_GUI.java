package com.simulationtown.GUI;

import com.lowdragmc.lowdraglib2.gui.factory.BlockUIMenuType;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.DataBindingBuilder;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.SimpleBinding;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import com.simulationtown.SimulationTown;
import com.simulationtown.towncenter.centerBlockEntity;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;

/** 镇中心的界面：左侧栏 + 右侧内容，命名、升级、放弃都在这里。 */
public final class centerblock_GUI {

    private centerblock_GUI() {
    }

    public static ModularUI create(BlockUIMenuType.BlockUIHolder holder) {
        // 从方块位置取回中心方块实体（服务端、客户端各有一份）
        BlockEntity be = holder.player.level().getBlockEntity(holder.pos);
        final centerBlockEntity center = be instanceof centerBlockEntity c ? c : null;

        // 输入框里最新的文字。服务端这一份由 stringC2S 持续写入，点"确定"时读它
        final String[] typedName = {""};

        // 当前显示的是哪一页：0 概览 / 1 居民 / 2 建筑 / 3 升级
        // 只在服务端改，文字由 S2C 绑定推给客户端
        final int[] page = {0};

        // ---- 标题：没名字显示"建立小镇"，有名字显示镇名 ----
        Label title = new Label();
        title.layout(l -> l.height(14));
        if (center != null) {
            // 判断写在界面里，但用 S2C 绑定：服务端算好推给客户端，客户端不自己猜
            title.bind(DataBindingBuilder.componentS2C(() -> {
                String n = center.town_name;
                return Component.literal(n == null || n.isEmpty() ? "建立小镇" : n);
            }).build());
        } else {
            title.setText("建立小镇");
        }

        // ---- 提示行 ----
        Label hint = new Label();
        hint.layout(l -> l.height(10));
        if (center != null) {
            hint.bind(DataBindingBuilder.componentS2C(() -> {
                String n = center.town_name;
                return Component.literal(n == null || n.isEmpty()
                        ? "给你的小镇取个名字（最多 16 个字），点右边『确定』"
                        : "镇长：" + holder.player.getName().getString());
            }).build());
        } else {
            hint.setText("给你的小镇取个名字，点右边『确定』");
        }

        // ---- 命名行：输入框 + 确定 ----
        TextField nameField = new TextField();
        nameField.setAnyString();
        nameField.layout(l -> l.flexGrow(1).height(18));
        nameField.bind(DataBindingBuilder.stringC2S(s -> typedName[0] = s).build());

        Button btnConfirm = new Button();
        btnConfirm.setText("确定");
        btnConfirm.layout(l -> l.width(44).height(18));
        btnConfirm.setOnServerClick(e -> {
            if (center == null) return;
            ServerPlayer sp = (ServerPlayer) holder.player;
            String name = typedName[0] == null ? "" : typedName[0].trim();
            if (name.isEmpty()) {
                sp.displayClientMessage(Component.literal("请先输入小镇名字"), true);
                return;
            }
            if (name.length() > 16) name = name.substring(0, 16);

            center.jianli(sp, name);
            center.setChanged();   // jianli 里没写 setChanged，补一句才会写进存档
            if (sp.getExistingDataOrNull(SimulationTown.TOWN_CENTER) == null) {
                sp.setData(SimulationTown.TOWN_CENTER, holder.pos);   // 兜底：玩家身上还没有镇坐标
            }
            if (center.getUUID() == null) {
                center.bangding(sp);                                   // 兜底：还没绑定镇长
            }
            // buildlib 人口系统：命名门槛解除。首次命名会补发初始 NPC
            // （放镇中心时没命名 → PopulationManager 当时不发，等这里解除门槛）
            if (sp.level() instanceof net.minecraft.server.level.ServerLevel sl) {
                // 首次命名（初始化标记还没打上）才发启动资金，改名重复点不会重复发
                boolean firstTime = !com.simulationtown.buildlib.population.PopulationManager.isInitialized(sl, holder.pos);
                com.simulationtown.buildlib.population.PopulationManager.markTownInitialized(sl, holder.pos);
                if (firstTime) {
                    String msg = center.add_jingji(sp);
                    if (!msg.isEmpty()) {
                        sp.displayClientMessage(Component.literal(msg), true);
                    }
                }
            }
            sp.displayClientMessage(Component.literal("小镇「" + name + "」建立成功"), true);
        });

        UIElement nameRow = new UIElement();
        nameRow.layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(4).height(18));
        nameRow.addChildren(nameField, btnConfirm);

        // 命名行的显隐不在这里定：它要和侧边栏一起切，见文件末尾的 namedLabel

        Label levelLabel = new Label();
        levelLabel.layout(l -> l.height(12));
        if (center != null) {
            // 服务端读 get_level()，数值会自动同步到客户端；升级后这里会跟着变
            levelLabel.bind(DataBindingBuilder.componentS2C(
                    () -> Component.literal("等级：" + center.get_level() + " / " + center.max_level)).build());
        } else {
            levelLabel.setText("等级：--");
        }

        // ---- 居民行：当前居民量 / 当前最大居民量 (概览页) ----
        Label popLabel = new Label();
        popLabel.layout(l -> l.height(12));
        if (center != null) {
            // NPC_count 由人口系统累加; now_max_resident 未升级=5, 升级后按等级覆盖
            popLabel.bind(DataBindingBuilder.componentS2C(
                    () -> Component.literal("居民：" + center.NPC_count + " / " + center.now_max_resident)).build());
        } else {
            popLabel.setText("居民：--");
        }

        // ---- 升级页专用内容：标题 / 材料行(物品图标+文字) / 经济行 ----
        // 显隐全部由文件末尾的 pageLabel 绑定控制 (只有停在升级页且未满级时才显示)
        Label upgradeTitle = new Label();
        upgradeTitle.layout(l -> l.height(12));
        upgradeTitle.setDisplay(false);

        ItemSlot upgradeIcon = new ItemSlot();
        upgradeIcon.layout(l -> l.width(18).height(18));
        if (center != null) {
            // 材料图标: 服务端按当前等级把所需物品推给客户端 (物品数量就是需求的数量)
            upgradeIcon.bind(DataBindingBuilder.itemStackS2C(() -> {
                if (page[0] != 3 || center.get_level() >= center.max_level) return ItemStack.EMPTY;
                UpgradeNeed need = needFor(center.get_level());
                return new ItemStack(need.item(), need.count());
            }).build());
        }

        Label upgradeItem = new Label();
        upgradeItem.layout(l -> l.flexGrow(1).height(16));
        upgradeItem.setDisplay(false);

        Label upgradeEco = new Label();
        upgradeEco.layout(l -> l.height(12));
        upgradeEco.setDisplay(false);

        // 升级后系数预告: 一行放不下会溢出面板, 拆成 GDP / 玩家经济两行
        Label upgradeCoeff = new Label();
        upgradeCoeff.layout(l -> l.height(12));
        upgradeCoeff.setDisplay(false);
        Label upgradeCoeff2 = new Label();
        upgradeCoeff2.layout(l -> l.height(12));
        upgradeCoeff2.setDisplay(false);

        if (center != null) {
            upgradeTitle.bind(DataBindingBuilder.componentS2C(() -> {
                if (page[0] != 3 || center.get_level() >= center.max_level) return Component.literal("");
                return Component.literal("升级到 " + (center.get_level() + 1) + " 级需要：");
            }).build());
            upgradeItem.bind(DataBindingBuilder.componentS2C(() -> {
                if (page[0] != 3 || center.get_level() >= center.max_level) return Component.literal("");
                UpgradeNeed need = needFor(center.get_level());
                int have = countItem(holder.player, need.item());
                return Component.literal((have >= need.count() ? "✔" : "✘") + " "
                        + need.item().getDescription().getString()
                        + " " + have + " / " + need.count());
            }).build());
            upgradeEco.bind(DataBindingBuilder.componentS2C(() -> {
                if (page[0] != 3 || center.get_level() >= center.max_level) return Component.literal("");
                UpgradeNeed need = needFor(center.get_level());
                double haveJingji = holder.player.getData(SimulationTown.PLAYER_JINGJI);
                String jingjiText = haveJingji == Math.floor(haveJingji)
                        ? String.valueOf((long) haveJingji) : String.format("%.2f", haveJingji);
                return Component.literal((haveJingji >= need.jingji() ? "✔" : "✘") + " 经济 "
                        + jingjiText + " / " + need.jingji());
            }).build());
            upgradeCoeff.bind(DataBindingBuilder.componentS2C(() -> {
                if (page[0] != 3 || center.get_level() >= center.max_level) return Component.literal("");
                int lv = center.get_level();
                return Component.literal("升级后：GDP 系数 " + fmt(gdpOf(lv)) + " → " + fmt(gdpOf(lv + 1)));
            }).build());
            upgradeCoeff2.bind(DataBindingBuilder.componentS2C(() -> {
                if (page[0] != 3 || center.get_level() >= center.max_level) return Component.literal("");
                int lv = center.get_level();
                return Component.literal("玩家经济系数 " + fmt(jcfOf(lv)) + " → " + fmt(jcfOf(lv + 1)));
            }).build());
        } else {
            upgradeTitle.setText("--");
            upgradeItem.setText("--");
            upgradeEco.setText("--");
        }

        // ---- 升级页专用按钮：只有停在升级页时才显示 ----
        Button btnDoUpgrade = new Button();
        btnDoUpgrade.setText("升级镇中心");
        btnDoUpgrade.layout(l -> l.width(96).height(18));
        btnDoUpgrade.setDisplay(false);
        // 只有停在升级页时才显示，显隐由文件末尾的 pageLabel 绑定控制
        // 真正的升级动作必须在服务端执行（要扣物品、扣经济、改数据）
        btnDoUpgrade.setOnServerClick(e -> {
            if (center == null) return;
            ServerPlayer sp = (ServerPlayer) holder.player;
            int before = center.get_level();
            center.shengji(sp);
            int after = center.get_level();
            if (after > before) {
                sp.displayClientMessage(Component.literal("小镇升级到 " + after + " 级"), true);
            } else {
                sp.displayClientMessage(Component.literal("材料或经济不够，升级失败"), true);
            }
        });

        UIElement content = new UIElement();
        content.layout(l -> l.flexDirection(FlexDirection.COLUMN)
                .flexGrow(1).heightPercent(100).paddingAll(8).gapAll(6));
        // 材料行: 图标 + 文字并排
        UIElement upgradeRow = new UIElement();
        upgradeRow.layout(l -> l.flexDirection(FlexDirection.ROW).height(18).gapAll(4));
        upgradeRow.addChildren(upgradeIcon, upgradeItem);
        upgradeRow.setDisplay(false);

        UIElement rest = new UIElement();
        rest.layout(l -> l.flexDirection(FlexDirection.COLUMN).flexGrow(1).gapAll(6));
        rest.addChildren(levelLabel, popLabel, upgradeTitle, upgradeRow, upgradeEco, upgradeCoeff, upgradeCoeff2, btnDoUpgrade);

        // 两个隐藏 Label：文字分别是"有没有名字""是不是升级页"，回调里据此切显隐
        Label namedLabel = new Label();
        namedLabel.setDisplay(false);
        Label pageLabel = new Label();
        pageLabel.setDisplay(false);

        content.addChildren(title, hint, nameRow, rest, namedLabel, pageLabel);

        // ---- 左侧边栏 ----
        UIElement sidebar = new UIElement();
        sidebar.layout(l -> l.flexDirection(FlexDirection.COLUMN)
                .width(88).heightPercent(100).gapAll(4));

        Button btnOverview = new Button();
        btnOverview.setText("概览");
        btnOverview.layout(l -> l.widthPercent(100).height(20));
        btnOverview.setOnServerClick(e -> page[0] = 0);

        Button btnUpgrade = new Button();
        btnUpgrade.setText("升级");
        btnUpgrade.layout(l -> l.widthPercent(100).height(20));
        // 只切到升级页，真正的升级在页内的"升级镇中心"按钮上，避免误点
        btnUpgrade.setOnServerClick(e -> page[0] = 3);

        // 两段式确认: 第一遍只弹红色警告 (actionbar), 第二遍才真放弃 (防手滑, 界面重开自动复位)
        // 注: Button 的文字无法像 Label 那样走绑定同步, 服务端 setText 客户端看不见, 所以确认态只靠警告提示
        final boolean[] abandonArmed = {false};
        Button btnAbandon = new Button();
        btnAbandon.setText("放弃小镇");
        btnAbandon.layout(l -> l.widthPercent(100).height(20));
        // 服务端回调：qingli 返回结果消息 —— 成功才关界面、删方块；没下界之星就只提示
        // 注意：玩家 removeData 只能清玩家附件；人口去重记录在维度 SavedData 里，
        // 必须调 PopulationManager.clearTown，否则同位置重建会出现"新镇不补 NPC"
        // (GDP 登记已迁往主程序镇中心 BE, 拆镇自动消失, 无需清理)
        btnAbandon.setOnServerClick(e -> {
            if (center == null) return;
            ServerPlayer sp = (ServerPlayer) holder.player;
            if (!abandonArmed[0]) {
                abandonArmed[0] = true;
                sp.displayClientMessage(Component.literal(
                        "⚠ 再点一次「放弃小镇」确认！小镇数据（经济/人口/住宅）将全部清空").withStyle(net.minecraft.ChatFormatting.RED), true);
                return;
            }
            abandonArmed[0] = false;
            String msg = center.qingli(sp);
            if ("已放弃小镇".equals(msg)) {
                if (sp.level() instanceof net.minecraft.server.level.ServerLevel sl) {
                    com.simulationtown.buildlib.population.PopulationManager.clearTown(sl, holder.pos);
                }
                sp.closeContainer();                       // 界面正盯着这个方块，先关掉
                sp.level().removeBlock(holder.pos, false); // 再删方块，不掉落物品
            }
            sp.displayClientMessage(Component.literal(msg), true);
        });

        sidebar.addChildren(btnOverview, btnUpgrade, btnAbandon);

        // ---- 根容器：左右两栏 ----
        UIElement root = new UIElement();
        root.layout(l -> l.flexDirection(FlexDirection.ROW)
                .width(320).height(200).paddingAll(6).gapAll(8));
        root.addClass("panel_bg");
        root.addChildren(sidebar, content);

        // ---- 没名字：只留命名界面；有名字：藏起命名行，显示侧边栏和正文 ----
        // center.name() 只有服务端有正确结果（客户端方块实体里没有 town_name），
        // 所以判断用 S2C 绑定推给客户端。onRemoteSyncReceived 在第一次同步时也会触发，
        // 而 registerListener 只在值变化时触发 —— 用它控件会一直停在初始状态。
        if (center != null) {
            namedLabel.bind(DataBindingBuilder.componentS2C(
                            () -> Component.literal(center.town_name != null && center.name() ? "1" : "0"))
                    .onRemoteSyncReceived(c -> {
                        boolean ok = "1".equals(c.getString());
                        nameRow.setDisplay(!ok);
                        sidebar.setDisplay(ok);
                        rest.setDisplay(ok);
                    }).build());

            // 页面切换: 服务端推 "页码"(概览) 或 "页码u"(升级页且未满级), 回调里统一切显隐 —
            // 镇长/等级行只在概览页显示, 升级内容只在升级页显示 (可 + 显隐全由服务端算, 客户端不猜)
            pageLabel.bind(DataBindingBuilder.componentS2C(() -> {
                boolean upgradePage = page[0] == 3 && center.get_level() < center.max_level;
                return Component.literal(page[0] + (upgradePage ? "u" : ""));
            }).onRemoteSyncReceived(c -> {
                String s = c.getString();
                boolean overview = s.startsWith("0");
                boolean upgrade = s.equals("3u");
                // 用 setDisplay 而不是 setVisible: 后者只是看不见但仍占布局空间, 页面切换后内容悬在中间
                title.setDisplay(overview);         // 镇名标题: 只在概览页
                hint.setDisplay(overview);          // 镇长行: 只在概览页
                levelLabel.setDisplay(overview);    // 等级行: 只在概览页
                popLabel.setDisplay(overview);      // 居民行: 只在概览页
                upgradeTitle.setDisplay(upgrade);
                upgradeRow.setDisplay(upgrade);
                upgradeEco.setDisplay(upgrade);
                upgradeCoeff.setDisplay(upgrade);
                upgradeCoeff2.setDisplay(upgrade);
                btnDoUpgrade.setDisplay(upgrade);
            }).build());
        } else {
            // 拿不到方块实体（理论上不会发生）：只留命名界面，别让玩家点出事
            nameRow.setDisplay(true);
            sidebar.setDisplay(false);
            rest.setDisplay(false);
        }

        GuiTheme.apply(root);
        return ModularUI.of(
                UI.of(root, StylesheetManager.INSTANCE.getStylesheetSafe(StylesheetManager.GDP)),
                holder.player);
    }

    // ======== 升级需求（服务端算） ========

    /** 每一级的升级需求: 材料 + 数量 + 经济 */
    private record UpgradeNeed(Item item, int count, int jingji) {
    }

    /** 按当前等级取需求。数值与 centerBlockEntity.shengji() 里的判断保持一致。 */
    private static UpgradeNeed needFor(int lv) {
        return switch (lv) {
            case 1 -> new UpgradeNeed(Items.IRON_INGOT, 64, 10);
            case 2 -> new UpgradeNeed(Items.GOLD_INGOT, 64, 500);
            case 3 -> new UpgradeNeed(Items.DIAMOND, 64, 5000);
            default -> new UpgradeNeed(Items.NETHER_STAR, 1, 20000);
        };
    }

    /** 各等级的 GDP 系数 (与 centerBlockEntity.get_GDP_coefficient() 一致)。 */
    private static double gdpOf(int lv) {
        return switch (lv) {
            case 1 -> 0.2;
            case 2 -> 0.25;
            case 3 -> 0.3;
            case 4 -> 0.35;
            case 5 -> 0.5;
            default -> 0.0;
        };
    }

    /** 各等级的玩家经济系数 (与 centerBlockEntity.shengji() 里 set 的值一致; 1 级为初始默认 0.1)。 */
    private static double jcfOf(int lv) {
        return switch (lv) {
            case 1 -> 0.1;
            case 2 -> 0.12;
            case 3 -> 0.15;
            case 4 -> 0.17;
            case 5 -> 0.3;
            default -> 0.1;
        };
    }

    /** 系数显示: 整数不带小数点, 小数原样 (0.2 → "0.2")。 */
    private static String fmt(double d) {
        return d == Math.floor(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    /** 数玩家背包里某种物品的总数。 */
    private static int countItem(Player p, Item item) {
        int n = 0;
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.is(item)) n += st.getCount();
        }
        return n;
    }
}
