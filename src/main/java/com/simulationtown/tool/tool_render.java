package com.simulationtown.tool;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

/**
 * 选区工具的客户端部分 (tool_ 的视觉升级配套, 仅客户端加载):
 * <ul>
 *   <li>{@link #onStateSync}: 收服务端 S2C 全量状态 → 存本地镜像</li>
 *   <li>{@link #onRenderLevel}: 选区模式中画选区框 — 黄色大框 (两点齐) +
 *       绿框 (第一个点) + 红框 (第二个点) + 白色准星指示框</li>
 *   <li>{@link #onClientTick}: ALT 键按下 → 发 C2S 确认选区 (不用回界面点「确定选区」)</li>
 * </ul>
 *
 * <p>渲染方案与旧预制附属 RegionSelectorEventHandler 一致 (经过验证):
 * AFTER_ENTITIES 阶段用 Tesselator 自建 mesh + BufferUploader.drawWithShader 提交。
 * RenderLevelStageEvent 的 line buffer 在更晚阶段会被 endBatch 掉, 所以不能用 renderLineBox。</p>
 */
@EventBusSubscriber(value = Dist.CLIENT, modid = "simulation_town")
public class tool_render {

    /** 本地镜像 (服务端 SelState 全量覆盖) */
    private static volatile boolean mode = false;
    private static volatile BlockPos p1;
    private static volatile BlockPos p2;

    /** 上一 tick 的 ALT 按键状态 (边沿触发: 只在按下瞬间响应一次) */
    private static boolean lastAltDown = false;

    public static void onStateSync(tool_payload.SelState s) {
        mode = s.mode();
        p1 = s.p1();
        p2 = s.p2();
    }

    // ==================== 渲染 ====================

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        if (!mode) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;

        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        MeshData faceMesh = null;
        MeshData lineMesh = null;
        try {
            Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
            pose.translate(-cam.x, -cam.y, -cam.z);
            Matrix4f poseMat = pose.last().pose();

            Tesselator tess = Tesselator.getInstance();

            // ---- 层 1: 半透明填充面 (QUADS), 选区体积感, 远处也一眼可见 ----
            BufferBuilder fb = tess.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            if (p1 != null && p2 != null) {
                drawBoxFaces(fb, poseMat,
                        Math.min(p1.getX(), p2.getX()), Math.min(p1.getY(), p2.getY()), Math.min(p1.getZ(), p2.getZ()),
                        Math.max(p1.getX(), p2.getX()) + 1.0f, Math.max(p1.getY(), p2.getY()) + 1.0f,
                        Math.max(p1.getZ(), p2.getZ()) + 1.0f,
                        1.0f, 0.9f, 0.2f, 0.15f);   // 黄: 选区整体
            }
            if (p1 != null) {
                drawBoxFaces(fb, poseMat,
                        p1.getX(), p1.getY(), p1.getZ(), p1.getX() + 1.0f, p1.getY() + 1.0f, p1.getZ() + 1.0f,
                        0.2f, 1.0f, 0.2f, 0.30f);   // 绿: 第一个点
            }
            if (p2 != null) {
                drawBoxFaces(fb, poseMat,
                        p2.getX(), p2.getY(), p2.getZ(), p2.getX() + 1.0f, p2.getY() + 1.0f, p2.getZ() + 1.0f,
                        1.0f, 0.3f, 0.2f, 0.30f);   // 红: 第二个点
            }
            faceMesh = fb.build();

            // ---- 层 2: 线框 (原尺寸 + 外扩 0.02 各画一遍, 叠出粗线观感) ----
            BufferBuilder bb = tess.begin(VertexFormat.Mode.DEBUG_LINES, DefaultVertexFormat.POSITION_COLOR);
            if (p1 != null && p2 != null) {
                drawBoxLines(bb, poseMat,
                        Math.min(p1.getX(), p2.getX()), Math.min(p1.getY(), p2.getY()), Math.min(p1.getZ(), p2.getZ()),
                        Math.max(p1.getX(), p2.getX()) + 1.0f, Math.max(p1.getY(), p2.getY()) + 1.0f,
                        Math.max(p1.getZ(), p2.getZ()) + 1.0f,
                        1.0f, 0.9f, 0.2f, 1.0f);    // 黄: 选区整体
            }
            if (p1 != null) {
                drawBoxLines(bb, poseMat,
                        p1.getX(), p1.getY(), p1.getZ(), p1.getX() + 1.0f, p1.getY() + 1.0f, p1.getZ() + 1.0f,
                        0.2f, 1.0f, 0.2f, 1.0f);    // 绿: 第一个点
            }
            if (p2 != null) {
                drawBoxLines(bb, poseMat,
                        p2.getX(), p2.getY(), p2.getZ(), p2.getX() + 1.0f, p2.getY() + 1.0f, p2.getZ() + 1.0f,
                        1.0f, 0.3f, 0.2f, 1.0f);    // 红: 第二个点
            }
            // 指示器小框 (白) - 鼠标所指方块/位置, 方便选空气方块 (不加填充, 单层线)
            if (mc.hitResult != null) {
                BlockPos crossPos = mc.hitResult.getType() == HitResult.Type.BLOCK
                        ? ((BlockHitResult) mc.hitResult).getBlockPos()
                        : BlockPos.containing(mc.hitResult.getLocation());
                drawBoxWireframe(bb, poseMat,
                        crossPos.getX(), crossPos.getY(), crossPos.getZ(),
                        crossPos.getX() + 1.0f, crossPos.getY() + 1.0f, crossPos.getZ() + 1.0f,
                        1.0f, 1.0f, 1.0f, 0.6f);
            }
            lineMesh = bb.build();

            // ---- 提交: 先画面再画线 (线在最上层) ----
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            RenderSystem.setShader(net.minecraft.client.renderer.GameRenderer::getPositionColorShader);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableCull();
            RenderSystem.disableDepthTest();   // 选区总在最前, 方便看
            RenderSystem.depthMask(false);
            if (faceMesh != null) {
                BufferUploader.drawWithShader(faceMesh);
            }
            if (lineMesh != null) {
                BufferUploader.drawWithShader(lineMesh);
            }
            RenderSystem.enableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
        } catch (Throwable t) {
            if (faceMesh != null) faceMesh.close();
            if (lineMesh != null) lineMesh.close();
        } finally {
            pose.popPose();
        }
    }

    /**
     * 画 AABB 线框, 原尺寸 + 外扩 0.02 各画一遍.
     * DEBUG_LINES 在 core profile 下固定 1px, 双层叠加出 ~2px 粗线观感, 更醒目.
     */
    private static void drawBoxLines(BufferBuilder bb, Matrix4f m,
                                     float x0, float y0, float z0,
                                     float x1, float y1, float z1,
                                     float r, float g, float b, float a) {
        drawBoxWireframe(bb, m, x0, y0, z0, x1, y1, z1, r, g, b, a);
        float e = 0.02f;
        drawBoxWireframe(bb, m, x0 - e, y0 - e, z0 - e, x1 + e, y1 + e, z1 + e, r, g, b, a);
    }

    /** 画 AABB 的 6 个半透明面 (QUADS). 给选区体积感, 远距离/复杂背景下也一眼可见. */
    private static void drawBoxFaces(BufferBuilder bb, Matrix4f m,
                                     float x0, float y0, float z0,
                                     float x1, float y1, float z1,
                                     float r, float g, float b, float a) {
        quad(bb, m, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, r, g, b, a);  // 底面
        quad(bb, m, x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, r, g, b, a);  // 顶面
        quad(bb, m, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, r, g, b, a);  // 北面 (z0)
        quad(bb, m, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, r, g, b, a);  // 南面 (z1)
        quad(bb, m, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, r, g, b, a);  // 西面 (x0)
        quad(bb, m, x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0, r, g, b, a);  // 东面 (x1)
    }

    private static void quad(BufferBuilder bb, Matrix4f m,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz,
                             float r, float g, float b, float a) {
        bb.addVertex(m, ax, ay, az).setColor(r, g, b, a);
        bb.addVertex(m, bx, by, bz).setColor(r, g, b, a);
        bb.addVertex(m, cx, cy, cz).setColor(r, g, b, a);
        bb.addVertex(m, dx, dy, dz).setColor(r, g, b, a);
    }

    /** 画 AABB 的 12 条边线. */
    private static void drawBoxWireframe(BufferBuilder bb, Matrix4f m,
                                         float x0, float y0, float z0,
                                         float x1, float y1, float z1,
                                         float r, float g, float b, float a) {
        // 底面 4 条
        line(bb, m, x0, y0, z0, x1, y0, z0, r, g, b, a);
        line(bb, m, x1, y0, z0, x1, y0, z1, r, g, b, a);
        line(bb, m, x1, y0, z1, x0, y0, z1, r, g, b, a);
        line(bb, m, x0, y0, z1, x0, y0, z0, r, g, b, a);
        // 顶面 4 条
        line(bb, m, x0, y1, z0, x1, y1, z0, r, g, b, a);
        line(bb, m, x1, y1, z0, x1, y1, z1, r, g, b, a);
        line(bb, m, x1, y1, z1, x0, y1, z1, r, g, b, a);
        line(bb, m, x0, y1, z1, x0, y1, z0, r, g, b, a);
        // 4 条柱
        line(bb, m, x0, y0, z0, x0, y1, z0, r, g, b, a);
        line(bb, m, x1, y0, z0, x1, y1, z0, r, g, b, a);
        line(bb, m, x1, y0, z1, x1, y1, z1, r, g, b, a);
        line(bb, m, x0, y0, z1, x0, y1, z1, r, g, b, a);
    }

    private static void line(BufferBuilder bb, Matrix4f m,
                             float x0, float y0, float z0,
                             float x1, float y1, float z1,
                             float r, float g, float b, float a) {
        bb.addVertex(m, x0, y0, z0).setColor(r, g, b, a);
        bb.addVertex(m, x1, y1, z1).setColor(r, g, b, a);
    }

    // ==================== 空气选点 ====================

    /**
     * 鼠标按键事件: 选区模式中, 左键/右键点到空气 (MISS) 时把视线终点上报服务端当选点.
     * 用 MouseButton.Pre 而不是 InteractionKeyMappingTriggered — 后者 1.21.1 对空气不可靠
     * (旧预制附属验证过的做法). BLOCK/ENTITY 命中走服务端 LeftClickBlock/RightClickBlock, 这里不管.
     */
    @SubscribeEvent
    public static void onMouseButton(InputEvent.MouseButton.Pre e) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || !mode) return;
        if (e.getAction() != GLFW.GLFW_PRESS) return;
        int btn = e.getButton();
        if (btn != GLFW.GLFW_MOUSE_BUTTON_LEFT && btn != GLFW.GLFW_MOUSE_BUTTON_RIGHT) return;
        // 只处理空气 (MISS): 视线终点当选点; 上报服务端走和方块点击同一套逻辑
        if (mc.hitResult == null || mc.hitResult.getType() != HitResult.Type.MISS) return;
        BlockPos p = BlockPos.containing(mc.hitResult.getLocation());
        boolean left = btn == GLFW.GLFW_MOUSE_BUTTON_LEFT;
        PacketDistributor.sendToServer(new tool_payload.SelectAir(p, left));
        e.setCanceled(true);   // 选区模式下空气点击不做原版行为 (不放物品/不破坏)
    }

    // ==================== ALT 键确认选区 ====================

    /**
     * 每 tick 检测 ALT 按下 (边沿触发): 选区模式中按 ALT = 直接确定选区,
     * 不用回工作范围界面点「确定选区」.
     * 用 InputConstants.isKeyDown + ClientTick 而不是 InputEvent.Key —
     * 旧附属验证过的做法, Key 事件在某些按键场景收不到.
     */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) {
            lastAltDown = false;
            return;
        }
        long window = mc.getWindow().getWindow();
        boolean altDown = com.mojang.blaze3d.platform.InputConstants.isKeyDown(window, GLFW.GLFW_KEY_LEFT_ALT)
                       || com.mojang.blaze3d.platform.InputConstants.isKeyDown(window, GLFW.GLFW_KEY_RIGHT_ALT);
        boolean altPress = altDown && !lastAltDown;
        lastAltDown = altDown;

        if (altPress && mode) {
            PacketDistributor.sendToServer(new tool_payload.ConfirmSel());
        }
    }

    private tool_render() {}
}
