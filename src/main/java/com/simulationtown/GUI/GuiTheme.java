package com.simulationtown.GUI;

import com.lowdragmc.lowdraglib2.gui.texture.SDFRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;

/**
 * 玻璃质感 UI 主题 (程序化生成, 零贴图资源):
 * 半透明深夜蓝底色 + 圆角 + 冰蓝细描边, hover 提亮、按下压暗.
 *
 * <h2>接入</h2>
 * 各 UI 的 {@code build()} 返回前调一行 {@code GuiTheme.apply(root)},
 * 根容器挂玻璃面板、递归给所有按钮换玻璃三态、输入框换暗玻璃.
 * 想全局换色只改本文件的色板常量即可.
 */
public final class GuiTheme {

    private GuiTheme() {}

    // ---- 色板 (ARGB): 白玻璃 ----
    /** 面板底色: ~53% 透明 亮白蓝 */
    static final int PANEL_BG = 0x86D8E2EE;
    /** 面板描边: ~60% 白 */
    static final int PANEL_BORDER = 0x99FFFFFF;
    /** 二级容器底色: 更透 */
    static final int SUB_BG = 0x60E8EEF4;
    /** 二级描边 */
    static final int SUB_BORDER = 0x55FFFFFF;
    /** 输入框底色: 淡白, 衬托文字 */
    static final int FIELD_BG = 0x5EEAF0F6;
    /** 输入框描边: 淡灰蓝 */
    static final int FIELD_BORDER = 0x66B8C8DA;
    /** 按钮三态: 极透白 → 悬停更白 → 按下灰蓝压暗 */
    static final int BTN_BASE = 0x44F4F8FC;
    static final int BTN_BASE_BORDER = 0x55FFFFFF;
    static final int BTN_HOVER = 0x70FFFFFF;
    static final int BTN_HOVER_BORDER = 0xAAFFFFFF;
    static final int BTN_PRESSED = 0x55AABCCF;
    static final int BTN_PRESSED_BORDER = 0x7790AECB;
    /** 默认文字色: 纯黑 (白玻璃上可读; 带 ChatFormatting 颜色的文字不受影响) */
    static final int TEXT_DARK = 0xE0000000;

    /** 面板背景 (根容器): 白玻璃 + 圆角 + 白细描边 */
    public static SDFRectTexture panel() {
        return SDFRectTexture.of(PANEL_BG)
            .setRadius(7)
            .setBorderColor(PANEL_BORDER)
            .setStroke(1.2f);
    }

    /** 二级容器 (行卡片/内嵌框): 更透 */
    public static SDFRectTexture panelSub() {
        return SDFRectTexture.of(SUB_BG)
            .setRadius(5)
            .setBorderColor(SUB_BORDER)
            .setStroke(1f);
    }

    /** 输入框: 淡白玻璃 + 淡灰蓝描边 */
    public static SDFRectTexture field() {
        return SDFRectTexture.of(FIELD_BG)
            .setRadius(4)
            .setBorderColor(FIELD_BORDER)
            .setStroke(1f);
    }

    /** 给单个按钮挂玻璃三态 (普通/悬停提亮/按下压暗) */
    public static Button glass(Button b) {
        b.buttonStyle(s -> s
            .baseTexture(SDFRectTexture.of(BTN_BASE)
                .setRadius(4).setBorderColor(BTN_BASE_BORDER).setStroke(1f))
            .hoverTexture(SDFRectTexture.of(BTN_HOVER)
                .setRadius(4).setBorderColor(BTN_HOVER_BORDER).setStroke(1.3f))
            .pressedTexture(SDFRectTexture.of(BTN_PRESSED)
                .setRadius(4).setBorderColor(BTN_PRESSED_BORDER).setStroke(1f)));
        return b;
    }

    /**
     * 一键换肤: 根容器挂白玻璃面板, 递归给所有按钮换玻璃三态、输入框换淡白玻璃;
     * 默认白文字转深蓝灰 (Component 自带 ChatFormatting 颜色的不动, 红绿黄提示照旧).
     * 在 UI 的 build() 返回前调用.
     */
    public static void apply(UIElement root) {
        root.style(s -> s.background(panel()));
        root.selfAndAllChildren().forEach(el -> {
            if (el instanceof Button b) {
                glass(b);
            } else if (el instanceof TextField tf) {
                tf.style(s -> s.background(field()));
            } else if (el instanceof com.lowdragmc.lowdraglib2.gui.ui.elements.TextElement te) {
                // 只给"没有自带颜色"的文字加深色; 红绿黄提示 (withStyle 设置过色) 保留原色.
                // 必须用 IMPORTANT 来源: 普通 set 会被 UI.of(root, stylesheet) 的样式表流程覆盖.
                // 黑字关阴影: 阴影是文字色 25% 亮度, 黑字加黑影 = 重影
                var c = te.getText();
                if (c == null || c.getStyle().getColor() == null) {
                    var ts = te.getTextStyle();
                    ts.setImportant(
                        com.lowdragmc.lowdraglib2.gui.ui.style.PropertyRegistry.TEXT_COLOR, TEXT_DARK);
                    ts.setImportant(
                        com.lowdragmc.lowdraglib2.gui.ui.style.PropertyRegistry.TEXT_SHADOW, Boolean.FALSE);
                }
            }
        });
    }
}
