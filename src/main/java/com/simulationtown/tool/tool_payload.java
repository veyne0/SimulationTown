package com.simulationtown.tool;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 选区工具的网络通道 (tool_ 的视觉升级配套):
 * <ul>
 *   <li>C2S {@link SelectAir}: 玩家对空气点击选点 (客户端监听 InteractionKeySelectClause 上报视线终点)</li>
 *   <li>S2C {@link SelState}: 服务端把选区状态整包 (模式 + 两点) 推给客户端,
 *       {@link tool_render} 收到后在世界里画选区线框</li>
 * </ul>
 */
public class tool_payload {

    /** C2S: 对空气选点. left=true → 第一个点 (左键), 否则第二个点 (右键). */
    public record SelectAir(BlockPos pos, boolean left) implements CustomPacketPayload {
        public static final Type<SelectAir> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath("simulation_town", "select_air"));
        public static final StreamCodec<FriendlyByteBuf, SelectAir> STREAM_CODEC =
                CustomPacketPayload.codec(SelectAir::write, SelectAir::read);

        private void write(FriendlyByteBuf buf) {
            buf.writeBlockPos(pos);
            buf.writeBoolean(left);
        }

        private static SelectAir read(FriendlyByteBuf buf) {
            return new SelectAir(buf.readBlockPos(), buf.readBoolean());
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** C2S: ALT 键确认选区 (无字段, 服务端走 work_range_ui.SESSIONS 找管理方块). */
    public record ConfirmSel() implements CustomPacketPayload {
        public static final Type<ConfirmSel> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath("simulation_town", "confirm_sel"));
        public static final StreamCodec<FriendlyByteBuf, ConfirmSel> STREAM_CODEC =
                CustomPacketPayload.codec(ConfirmSel::write, ConfirmSel::read);

        private void write(FriendlyByteBuf buf) {}

        private static ConfirmSel read(FriendlyByteBuf buf) {
            return new ConfirmSel();
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** S2C: 选区状态整包. p1/p2 可为 null (还没选). 客户端 tool_render 全量覆盖本地镜像. */
    public record SelState(boolean mode, BlockPos p1, BlockPos p2) implements CustomPacketPayload {
        public static final Type<SelState> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath("simulation_town", "sel_state"));
        public static final StreamCodec<FriendlyByteBuf, SelState> STREAM_CODEC =
                CustomPacketPayload.codec(SelState::write, SelState::read);

        private void write(FriendlyByteBuf buf) {
            buf.writeBoolean(mode);
            buf.writeBoolean(p1 != null);
            if (p1 != null) buf.writeBlockPos(p1);
            buf.writeBoolean(p2 != null);
            if (p2 != null) buf.writeBlockPos(p2);
        }

        private static SelState read(FriendlyByteBuf buf) {
            boolean mode = buf.readBoolean();
            BlockPos p1 = buf.readBoolean() ? buf.readBlockPos() : null;
            BlockPos p2 = buf.readBoolean() ? buf.readBlockPos() : null;
            return new SelState(mode, p1, p2);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    @EventBusSubscriber(modid = "simulation_town", bus = EventBusSubscriber.Bus.MOD)
    public static final class Reg {

        @SubscribeEvent
        public static void onRegister(RegisterPayloadHandlersEvent event) {
            PayloadRegistrar reg = event.registrar("simulation_town");
            reg.playToServer(SelectAir.TYPE, SelectAir.STREAM_CODEC,
                    (payload, ctx) -> ctx.enqueueWork(() ->
                            tool_.onAirSelect((ServerPlayer) ctx.player(), payload.pos(), payload.left())));
            reg.playToServer(ConfirmSel.TYPE, ConfirmSel.STREAM_CODEC,
                    (payload, ctx) -> ctx.enqueueWork(() ->
                            tool_.confirmFromKey((ServerPlayer) ctx.player())));
            reg.playToClient(SelState.TYPE, SelState.STREAM_CODEC,
                    (payload, ctx) -> ctx.enqueueWork(() ->
                            tool_render.onStateSync(payload)));
        }
    }

    private tool_payload() {}
}
