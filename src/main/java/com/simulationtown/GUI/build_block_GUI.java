package com.simulationtown.GUI;

import com.buildlib.api.BuildLibApi;
import com.buildlib.structure.BlockData;
import com.buildlib.structure.BuildingInfo;
import com.buildlib.structure.BuildingScanner;
import com.buildlib.structure.StructureNbtParser;
import com.lowdragmc.lowdraglib2.gui.factory.BlockUIMenuType;
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.DataBindingBuilder;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 建筑方块（蓝图列表 / 导入 / 预览）的界面。 */
public final class build_block_GUI {

    private build_block_GUI() {
    }

    // 和 building_info.() 里的四个目录一一对应
    private static final String[] CATEGORIES = {"residence", "agriculture", "industry", "special"};
    private static final String[] CATEGORY_NAMES = {"住宅", "农业", "工业", "特殊"};

    // 每个分类对应的「管理方块」：buildlib 用它校验这个 nbt 里到底有没有该类建筑的管理方块。
    // 没有 → 客户端不开预览，服务端在点「建造」时也会拒绝。
    private static final Map<String, String> MANAGER_BLOCK = Map.of(
            "residence", "simulation_town:residence_block",
            "agriculture", "simulation_town:agriculture_block",
            "industry", "simulation_town:industry_block",
            "special", "simulation_town:special_block");

    // 建筑 nbt 的根目录（游戏目录下）。
    // buildlib 自带的默认根目录是 "simulation_town_buliding"（少一个 i），我们用自己这个名字，所以每次显式传进去。
    private static final String ROOT_DIR = "simulation_town_buliding";

    // 每页几张卡片。控件树两端必须一样，所以槽位数是写死的，只是每张卡显示的文字会变
    private static final int PAGE_SIZE = 4;

    /** 列表里的一行：名字 + 尺寸 + 方块数 + 价格（json 的 cost，0 = 免费；资金 double 支持小数）。 */
    private record Entry(String category, String name, String path, String size, int blocks, double cost) {
    }

    /** 从 nbt 里解析出来的信息（按文件修改时间缓存，文件不变就不重复解析）。 */
    private record Meta(String size, int blocks) {
    }

    private static final Map<String, Meta> META_CACHE = new HashMap<>();
    private static List<Entry> entries = List.of();
    private static long cacheAt = 0L;

    /** 让下一次扫描重新读盘（导入完成后调用） */
    public static void refresh() {
        cacheAt = 0L;
    }

    // ---------------- 扫描 + 解析 ----------------

    private static List<Entry> all() {
        long now = System.currentTimeMillis();
        if (cacheAt == 0L || now - cacheAt > 2000L) {
            rebuild();
            cacheAt = now;
        }
        return entries;
    }

    /** 真正读盘：扫当前建筑包 zip + 给每个建筑补尺寸/方块数/价格。2 秒最多跑一次。 */
    private static void rebuild() {
        List<Entry> out = new ArrayList<>();
        Path pack = com.simulationtown.building.BuildPackManager.currentPackPath();
        if (pack == null) {          // 未选包: 列表为空, title 提示去选包
            entries = out;
            return;
        }
        for (BuildingInfo bi : BuildingScanner.scanZip(pack, CATEGORIES)) {
            Meta meta = metaOf(pack, bi.category(), bi.name());
            // 价格在伴生 json（"cost" 字段），没有 = 0 免费。json 小，rebuild 本身有 2 秒缓存
            double cost = com.simulationtown.buildlib.api.NpcBuildApi.costFor(bi.category() + "/" + bi.name());
            out.add(new Entry(bi.category(), bi.name(), pack.toString(), meta.size(), meta.blocks(), cost));
        }
        entries = out;
    }

    /**
     * 尺寸和方块数：buildlib 只有「读 nbt + 解析方块列表」的 API，尺寸由方块坐标自己算。
     * 来源是建筑包 zip (pack!/category/name.nbt)，缓存 key 用 包名|分类|建筑名。
     */
    private static Meta metaOf(Path pack, String category, String name) {
        try {
            String key = pack.getFileName() + "|" + category + "|" + name;
            Meta cached = META_CACHE.get(key);
            if (cached != null) return cached;

            byte[] data = BuildingScanner.readPackNbtBytes(pack, category, name);
            if (data == null) return new Meta("?", 0);
            CompoundTag tag = StructureNbtParser.readNbtAuto(data);
            List<BlockData> blocks = StructureNbtParser.parseBlocks(tag);
            if (blocks.isEmpty()) {
                // 有些 nbt 外面多包了一层，buildlib 自己有解包方法
                blocks = StructureNbtParser.parseBlocks(StructureNbtParser.unwrapNestedRoot(tag));
            }
            if (blocks.isEmpty()) return new Meta("?", 0);

            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
            int count = 0;
            for (BlockData b : blocks) {
                BlockState st = b.state();
                // nbt 里通常连空气一起存了，全算进去数字就没意义了（一个 5×1×6 的房子会显示 30）
                if (st.isAir() || st.is(Blocks.STRUCTURE_VOID)) continue;
                count++;
                var pos = b.pos();
                minX = Math.min(minX, pos.getX());
                minY = Math.min(minY, pos.getY());
                minZ = Math.min(minZ, pos.getZ());
                maxX = Math.max(maxX, pos.getX());
                maxY = Math.max(maxY, pos.getY());
                maxZ = Math.max(maxZ, pos.getZ());
            }
            if (count == 0) return new Meta("?", 0);

            Meta meta = new Meta(
                    (maxX - minX + 1) + " × " + (maxY - minY + 1) + " × " + (maxZ - minZ + 1),
                    count);
            META_CACHE.put(key, meta);
            return meta;
        } catch (Throwable t) {
            return new Meta("?", 0);   // 坏文件不阻断列表
        }
    }

    // ---------------- 按分类取第几行 ----------------

    private static Entry at(String cat, int idx) {
        if (idx < 0) return null;
        int seen = 0;
        for (Entry e : all()) {
            if (!e.category().equals(cat)) continue;
            if (seen == idx) return e;
            seen++;
        }
        return null;
    }

    private static int countOf(String cat) {
        int n = 0;
        for (Entry e : all()) if (e.category().equals(cat)) n++;
        return n;
    }

    private static int pages(String cat) {
        int n = countOf(cat);
        return Math.max(1, (n + PAGE_SIZE - 1) / PAGE_SIZE);
    }

    private static String categoryName(String cat) {
        for (int i = 0; i < CATEGORIES.length; i++) {
            if (CATEGORIES[i].equals(cat)) return CATEGORY_NAMES[i];
        }
        return cat;
    }

    private static String nameText(String cat, int page, int i) {
        Entry e = at(cat, page * PAGE_SIZE + i);
        return e == null ? "" : e.name();
    }

    private static String metaText(String cat, int page, int i) {
        Entry e = at(cat, page * PAGE_SIZE + i);
        return e == null ? "" : e.size() + " · " + e.blocks() + " 方块";
    }

    private static String priceText(String cat, int page, int i) {
        Entry e = at(cat, page * PAGE_SIZE + i);
        if (e == null) return "";
        return e.cost() > 0 ? "价格：" + (e.cost() == Math.floor(e.cost())
                ? String.valueOf((long) e.cost()) : String.format("%.2f", e.cost())) : "价格：免费";
    }

    // ---------------- 界面 ----------------

    /** 记住每个玩家的选建筑状态, 重开界面时恢复: [0]=分类 [1]=页面模式(list/pack) */
    private static final java.util.Map<UUID, String[]> LAST_STATE = new java.util.HashMap<>();
    /** 记住每个玩家的页码, 重开界面时恢复: [0]=建筑列表页 [1]=选包页 */
    private static final java.util.Map<UUID, int[]> LAST_PAGE = new java.util.HashMap<>();

    public static ModularUI create(BlockUIMenuType.BlockUIHolder holder) {

        // 当前选中的分类 + 页码 + 页面模式。按钮点击都发到服务端执行，所以状态以服务端为准；
        // 客户端要靠隐藏 Label 的绑定才知道现在选的是哪个分类（拼 nbt 路径用）。
        // 状态按玩家记忆: 上次开到哪个分类/哪一页/哪个模式, 这次原样恢复。
        final UUID pid = holder.player.getUUID();
        final String[] lastState = LAST_STATE.computeIfAbsent(pid, k -> new String[]{CATEGORIES[0], "list"});
        final int[] lastPage = LAST_PAGE.computeIfAbsent(pid, k -> new int[]{0, 0});
        final String[] selected = {lastState[0]};
        final int[] page = {Math.max(0, lastPage[0])};
        final String[] mode = {lastState[1]};

        UIElement root = new UIElement();
        root.layout(l -> l.flexDirection(FlexDirection.ROW).width(320).height(196).paddingAll(6).gapAll(8));
        root.addClass("panel_bg");

        // ---------- 左：四个分类 + 刷新 + 导入（窄栏，把宽度让给卡片）----------
        UIElement sidebar = new UIElement();
        sidebar.layout(l -> l.flexDirection(FlexDirection.COLUMN).width(56).heightPercent(100).gapAll(3));

        for (int i = 0; i < CATEGORIES.length; i++) {
            final String cat = CATEGORIES[i];
            Button btn = new Button();
            btn.setText(CATEGORY_NAMES[i]);
            btn.layout(l -> l.widthPercent(100).height(15));
            btn.setOnServerClick(e -> {
                selected[0] = cat;
                page[0] = 0;        // 换分类回到第一页
                lastState[0] = cat;
                lastPage[0] = 0;
            });
            sidebar.addChild(btn);
        }

        Button btnRefresh = new Button();
        btnRefresh.setText("刷新");
        btnRefresh.layout(l -> l.widthPercent(100).height(15));
        btnRefresh.setOnServerClick(e -> cacheAt = 0L); // 让下一次扫描重新读盘
        sidebar.addChild(btnRefresh);

        // 选建筑包：建筑文件夹只放 zip 包，这里切换当前包（全镇生效，记住在 _current_pack.txt）
        Button btnPack = new Button();
        btnPack.setText("选包");
        btnPack.layout(l -> l.widthPercent(100).height(15));
        btnPack.setOnServerClick(e -> { mode[0] = "pack"; lastState[1] = "pack"; });
        sidebar.addChild(btnPack);

        // ---------- 右：卡片列表（点卡片进预览）----------
        UIElement content = new UIElement();
        content.layout(l -> l.flexDirection(FlexDirection.COLUMN).flexGrow(1).heightPercent(100).gapAll(2));

        Label title = new Label();
        title.layout(l -> l.height(13));
        title.bind(DataBindingBuilder.componentS2C(() -> Component.literal(
                com.simulationtown.building.BuildPackManager.currentPackPath() == null
                        ? "建筑 - 请先点「选包」选择建筑包"
                        : "建筑 - " + categoryName(selected[0]) + "（" + countOf(selected[0]) + "）")).build());
        content.addChild(title);

        Label hint = new Label();
        hint.layout(l -> l.height(10));
        hint.bind(DataBindingBuilder.componentS2C(() -> Component.literal("左键卡片 = 放置预览，右键 = 查看材料")).build());
        content.addChild(hint);

        // 把「当前分类」推给客户端：绑定塞进一个隐藏 Label（SimpleBinding 的监听器初始不触发，所以走绑定）
        Label catLabel = new Label();
        catLabel.bind(DataBindingBuilder.componentS2C(() -> Component.literal(selected[0])).build());
        catLabel.setVisible(false);
        content.addChild(catLabel);

        // 卡片网格：2×2。行用 flexGrow 平分剩余高度 → 卡片自动铺满右侧，下面不再留空
        UIElement cards = new UIElement();
        cards.layout(l -> l.flexDirection(FlexDirection.COLUMN).widthPercent(100).flexGrow(1).gapAll(3));
        content.addChild(cards);

        for (int row = 0; row < PAGE_SIZE / 2; row++) {
            UIElement rowEl = new UIElement();
            rowEl.layout(l -> l.flexDirection(FlexDirection.ROW).widthPercent(100).flexGrow(1).gapAll(3));
            cards.addChild(rowEl);

            for (int col = 0; col < 2; col++) {
                final int slot = row * 2 + col;

                UIElement card = new UIElement();
                card.layout(l -> l.flexDirection(FlexDirection.COLUMN).flexGrow(1).heightPercent(100)
                        .paddingAll(4).gapAll(3));
                card.addClass("panel_bg");

                Label cardName = new Label();
                cardName.layout(l -> l.height(12));
                cardName.bind(DataBindingBuilder.componentS2C(
                        () -> Component.literal(nameText(selected[0], page[0], slot))).build());

                Label cardMeta = new Label();
                cardMeta.layout(l -> l.height(10));
                cardMeta.bind(DataBindingBuilder.componentS2C(
                        () -> Component.literal(metaText(selected[0], page[0], slot))).build());

                Label cardPrice = new Label();
                cardPrice.layout(l -> l.height(10));
                cardPrice.bind(DataBindingBuilder.componentS2C(
                        () -> Component.literal(priceText(selected[0], page[0], slot))).build());

                // 这一页没这么多建筑时把整张卡藏起来。
                // SimpleBinding.registerListener 在第一次同步时不触发，所以用 onRemoteSyncReceived：
                // 它就是在「收到对面推来的值」时调用，包括第一次。
                Label visLabel = new Label();
                visLabel.setVisible(false);
                visLabel.bind(DataBindingBuilder.componentS2C(
                                () -> Component.literal(at(selected[0], page[0] * PAGE_SIZE + slot) != null ? "1" : "0"))
                        .onRemoteSyncReceived(c -> card.setVisible("1".equals(c.getString())))
                        .build());

                card.addChildren(visLabel, cardName, cardMeta, cardPrice);

                // 点这一张 → 打开 buildlib 的幽灵方块预览（客户端事件，openPreview 是纯客户端 API）
                card.addEventListener(UIEvents.CLICK, e -> {
                    if (e.button != 0) return;   // 只处理左键; 右键走下面的服务端监听开材料清单
                    String n = cardName.getText().getString();
                    String cat = catLabel.getText().getString();
                    if (n.isEmpty() || cat.isEmpty()) return;
                    String required = MANAGER_BLOCK.get(cat);
                    if (required == null) return;
                    // 建筑在包 zip 里: 读出 nbt 直接开预览 (不落盘)
                    Path pack = com.simulationtown.building.BuildPackManager.currentPackPath();
                    if (pack == null) return;
                    byte[] data = BuildingScanner.readPackNbtBytes(pack, cat, n);
                    if (data == null) return;
                    CompoundTag tag;
                    try {
                        tag = StructureNbtParser.readNbtAuto(data);
                    } catch (Exception ex) {
                        return;
                    }
                    // 第 2 参数 "分类/文件名"：建造完成事件里原样传回，用来写回方块实体
                    // 第 3 参数：管理方块，nbt 里没有它 → 客户端不开预览，服务端也拒绝建造
                    // 第 4 参数 managerOnly：只放管理方块（本体等玩家雇佣 NPC 逐块盖）
                    BuildLibApi.openPreviewNbt(tag, cat + "/" + n, required, true);
                });

                // 右键卡片 → 打开该建筑的蓝图材料清单（服务端监听）
                card.addServerEventListener(UIEvents.MOUSE_DOWN, ev -> {
                    if (ev.button != 1) return;   // 1 = 右键
                    Entry bi = at(selected[0], page[0] * PAGE_SIZE + slot);
                    if (bi == null) return;
                    if (holder.player instanceof net.minecraft.server.level.ServerPlayer sp) {
                        build_material_gui.openBlueprint(sp, selected[0] + "/" + bi.name(), holder.pos);
                    }
                });

                rowEl.addChild(card);
            }
        }

        // ---------- 翻页 ----------
        UIElement footer = new UIElement();
        footer.layout(l -> l.flexDirection(FlexDirection.ROW).widthPercent(100).height(14).gapAll(4));

        Button btnPrev = new Button();
        btnPrev.setText("<");
        btnPrev.layout(l -> l.width(20).height(14));
        btnPrev.setOnServerClick(e -> { page[0] = Math.max(0, page[0] - 1); lastPage[0] = page[0]; });

        Label pageLabel = new Label();
        pageLabel.layout(l -> l.flexGrow(1).height(14));
        pageLabel.bind(DataBindingBuilder.componentS2C(() -> Component.literal(
                "第 " + (page[0] + 1) + " / " + pages(selected[0]) + " 页")).build());

        Button btnNext = new Button();
        btnNext.setText(">");
        btnNext.layout(l -> l.width(20).height(14));
        btnNext.setOnServerClick(e -> { page[0] = Math.min(pages(selected[0]) - 1, page[0] + 1); lastPage[0] = page[0]; });

        footer.addChildren(btnPrev, pageLabel, btnNext);
        content.addChild(footer);

        // ---------- 选包页 (默认隐藏, 点「选包」切过来) ----------
        // 一页一个包: 图标(png) / 名字 / 作者+描述(json) / 选择按钮 + 分页
        UIElement packPage = new UIElement();
        packPage.layout(l -> l.flexDirection(FlexDirection.COLUMN).flexGrow(1).heightPercent(100)
                .paddingAll(6).gapAll(3));
        packPage.addClass("panel_bg");
        packPage.setDisplay(false);

        final List<String> packs = com.simulationtown.building.BuildPackManager.listPacks();
        final int[] packIdx = {Math.max(0, Math.min(lastPage[1], Math.max(0, packs.size() - 1)))};

        // 包图标 (zip 内同名 png; 没有则占位灰框) — 客户端 applyPackIcon, 由底部隐藏同步 Label 触发
        UIElement packIcon = new UIElement();
        packIcon.layout(l -> l.width(64).height(64));

        Label packNameL = new Label();
        packNameL.layout(l -> l.height(12));
        packNameL.bind(DataBindingBuilder.componentS2C(() -> Component.literal(
                packAt(packs, packIdx[0]) == null ? "（没有建筑包）"
                        : com.simulationtown.building.BuildPackManager.packMeta(packAt(packs, packIdx[0])).name()
                        + (packAt(packs, packIdx[0]).equals(com.simulationtown.building.BuildPackManager.currentPack())
                                ? "（当前）" : ""))).build());

        Label packAuthorL = new Label();
        packAuthorL.layout(l -> l.height(10));
        packAuthorL.bind(DataBindingBuilder.componentS2C(() -> Component.literal(
                packAt(packs, packIdx[0]) == null ? ""
                        : "作者：" + com.simulationtown.building.BuildPackManager.packMeta(packAt(packs, packIdx[0])).author())).build());
        // 描述: LDLib2 Label 不自动换行 → 拆 3 行, 由 packSync 收到同步时在客户端 setText
        Label descL1 = new Label();
        Label descL2 = new Label();
        Label descL3 = new Label();
        descL1.layout(l -> l.height(10));
        descL2.layout(l -> l.height(10));
        descL3.layout(l -> l.height(10));
        descL1.setText("");
        descL2.setText("");
        descL3.setText("");

        Button btnSelect = new Button();
        btnSelect.setText("选择此包");
        btnSelect.layout(l -> l.widthPercent(100).height(15));
        btnSelect.setOnServerClick(e -> {
            String name = packAt(packs, packIdx[0]);
            if (name == null) return;
            if (name.equals(com.simulationtown.building.BuildPackManager.currentPack())) return;   // 已是当前包, 不动
            com.simulationtown.building.BuildPackManager.setPack(name);
            cacheAt = 0L;          // 换包后重建列表
            mode[0] = "list";      // 回建筑列表
            lastState[1] = "list";
        });

        // 分页 footer
        UIElement packFooter = new UIElement();
        packFooter.layout(l -> l.flexDirection(FlexDirection.ROW).widthPercent(100).height(14).gapAll(4));
        Button pPrev = new Button();
        pPrev.setText("<");
        pPrev.layout(l -> l.width(20).height(14));
        pPrev.setOnServerClick(e -> { packIdx[0] = Math.max(0, packIdx[0] - 1); lastPage[1] = packIdx[0]; });
        Label pPageL = new Label();
        pPageL.layout(l -> l.flexGrow(1).height(14));
        pPageL.bind(DataBindingBuilder.componentS2C(() -> Component.literal(
                packs.isEmpty() ? "0 / 0"
                        : (packIdx[0] + 1) + " / " + packs.size())).build());
        Button pNext = new Button();
        pNext.setText(">");
        pNext.layout(l -> l.width(20).height(14));
        pNext.setOnServerClick(e -> { packIdx[0] = Math.min(packs.size() - 1, packIdx[0] + 1); lastPage[1] = packIdx[0]; });
        Button pBack = new Button();
        pBack.setText("返回");
        pBack.layout(l -> l.width(34).height(14));
        pBack.setOnServerClick(e -> { mode[0] = "list"; lastState[1] = "list"; });
        packFooter.addChildren(pPrev, pPageL, pNext, pBack);

        // 隐藏同步 Label: 把当前页包名 (含"（当前）"标记) 推给客户端,
        // 收到时刷新图标 + 切换选择按钮文案
        Label packSync = new Label();
        packSync.setVisible(false);
        packSync.bind(DataBindingBuilder.componentS2C(() -> Component.literal(
                packAt(packs, packIdx[0]) == null ? ""
                        : packAt(packs, packIdx[0])
                        + (packAt(packs, packIdx[0]).equals(com.simulationtown.building.BuildPackManager.currentPack())
                                ? "（当前）" : "")))
                .onRemoteSyncReceived(c -> {
                    String s = c.getString();
                    boolean cur = s.endsWith("（当前）");
                    String name = cur ? s.substring(0, s.length() - "（当前）".length()) : s;
                    applyPackIcon(packIcon, name);
                    btnSelect.setText(cur ? "当前已选择此建筑包" : "选择此包");
                    // 描述切行显示 (中文字算 2 个单位, 每行最多 52 单位 ≈ 26 个中文字, 超过 3 行截断加 …)
                    String desc = "";
                    if (!name.isEmpty()) {
                        var meta = com.simulationtown.building.BuildPackManager.packMeta(name);
                        if (meta != null && meta.description() != null) desc = meta.description();
                    }
                    List<String> lines = wrapText(desc, 52, 3);
                    descL1.setText(!lines.isEmpty() ? lines.get(0) : "");
                    descL2.setText(lines.size() > 1 ? lines.get(1) : "");
                    descL3.setText(lines.size() > 2 ? lines.get(2) : "");
                }).build());

        packPage.addChildren(packIcon, packNameL, packAuthorL, descL1, descL2, descL3, btnSelect, packFooter, packSync);

        // 页面显隐: mode 推给两端, 收到值时切换 (setDisplay = 不占布局, 和 centerblock 同款)
        Label modeLabel = new Label();
        modeLabel.setVisible(false);
        modeLabel.bind(DataBindingBuilder.componentS2C(() -> Component.literal(mode[0]))
                .onRemoteSyncReceived(c -> {
                    boolean packMode = "pack".equals(c.getString());
                    content.setDisplay(!packMode);
                    packPage.setDisplay(packMode);
                }).build());

        root.addChildren(sidebar, content, packPage, modeLabel);
        GuiTheme.apply(root);
        return ModularUI.of(UI.of(root, StylesheetManager.INSTANCE.getStylesheetSafe(StylesheetManager.GDP)), holder.player);
    }

    // ---------------- 选包页辅助 ----------------

    /** 按显示宽度切行 (中文/全角字符算 2, 其余算 1); 超出 maxLines 的内容截断, 最后一行以 … 结尾 */
    private static List<String> wrapText(String text, int width, int maxLines) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        StringBuilder line = new StringBuilder();
        int w = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            int cw = (ch > 255) ? 2 : 1;
            if (w + cw > width) {
                out.add(line.toString());
                if (out.size() == maxLines) {
                    // 行数用尽还有剩余 → 最后一行截一字换成 …
                    if (i < text.length()) {
                        String last = out.get(maxLines - 1);
                        out.set(maxLines - 1, last.substring(0, Math.max(0, last.length() - 1)) + "…");
                    }
                    return out;
                }
                line.setLength(0);
                w = 0;
            }
            line.append(ch);
            w += cw;
        }
        if (line.length() > 0) out.add(line.toString());
        return out;
    }

    /** 第 idx 个包名 (越界/无包返回 null). */
    private static String packAt(List<String> packs, int idx) {
        if (packs == null || packs.isEmpty() || idx < 0 || idx >= packs.size()) return null;
        return packs.get(idx);
    }

    /** 已配好的包图标纹理模板 (packName → SpriteTexture, 客户端). */
    private static final Map<String, com.lowdragmc.lowdraglib2.gui.texture.SpriteTexture> ICON_TEX = new HashMap<>();
    private static int iconSeq = 0;

    /**
     * 把包图标 (zip 内同名 png/jpg) 注册成动态纹理并设为元素背景 (纯客户端).
     * 没有图标 / 图片解不开 → 半透明占位框.
     */
    private static void applyPackIcon(UIElement box, String packName) {
        var meta = com.simulationtown.building.BuildPackManager.packMeta(packName);
        byte[] png = meta == null ? null : meta.icon();
        com.simulationtown.SimulationTown.LOGGER.info("[选包图标] pack={} meta={} iconBytes={}",
                packName, meta != null, png == null ? -1 : png.length);   // 诊断: 图标为何没显示
        if (png == null) {
            box.style(s -> s.background(new com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture(0x30FFFFFF)));
            return;
        }
        var tex = ICON_TEX.computeIfAbsent(packName, k -> {
            try {
                var img = com.mojang.blaze3d.platform.NativeImage
                        .read(new java.io.ByteArrayInputStream(png));
                int w = img.getWidth(), h = img.getHeight();
                com.simulationtown.SimulationTown.LOGGER.info("[选包图标] 解码成功 {}x{}", w, h);
                var dyn = new net.minecraft.client.renderer.texture.DynamicTexture(img);
                dyn.upload();   // 必须: 构造不会自动上传 GPU, 不传就是未初始化纹理 → 花屏条纹
                var rl = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                        "simulation_town", "pack_icon_" + (iconSeq++));
                net.minecraft.client.Minecraft.getInstance().getTextureManager().register(rl, dyn);
                // 不调 setSprite: DynamicTexture 没实现 ldlib2 的 ITextureSize (只注入了 SimpleTexture),
                // getImageSize() 会退化成 1x1, setSprite 的像素坐标会算出 426 倍 UV → 花屏.
                // spriteSize 留 (0,0) 时 UV 自动回落 0..1 全图 (旧预制附属验证过的用法).
                return com.lowdragmc.lowdraglib2.gui.texture.SpriteTexture.of(rl);
            } catch (Exception e) {
                com.simulationtown.SimulationTown.LOGGER.warn("[选包图标] 解码/注册失败: {}", e.toString());
                return null;
            }
        });
        if (tex == null) {
            box.style(s -> s.background(new com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture(0x30FFFFFF)));
            return;
        }
        box.style(s -> s.background(tex.copy()));
    }
}
