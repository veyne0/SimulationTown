package com.simulationtown.NPC;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.VillagerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import static com.simulationtown.NPC.NPC.NPC_STATE;

@EventBusSubscriber(modid = "simulation_town", value = Dist.CLIENT)
public class NPC_render {
    public static int skincount=10;
    @SubscribeEvent
    static void onRenderers(EntityRenderersEvent.RegisterRenderers e) {
        e.registerEntityRenderer(NPC_register.NPC.get(), ctx ->
                new HumanoidMobRenderer<>(ctx,
                        new PlayerModel<>(ctx.bakeLayer(ModelLayers.PLAYER),true),
                        0.5f) {
                    @Override
                    public ResourceLocation getTextureLocation(NPC entity) {
                        return ResourceLocation.fromNamespaceAndPath("simulation_town",
                                "textures/entity/npc_" + entity.getSkinIndex() + ".png");
                    }
                    @Override
                    protected void renderNameTag(NPC entity, Component displayName, PoseStack poseStack, MultiBufferSource buffer, int packedLight, float partialTick){
                        super.renderNameTag(entity, displayName, poseStack, buffer, packedLight, partialTick);
                        String ns = entity.get_npc_state();
                        if (ns == null || ns.isEmpty()) return;
                        poseStack.pushPose();
                        poseStack.translate(0.0D, 0.3D, 0.0D);
                        super.renderNameTag(entity, Component.literal(ns), poseStack, buffer, packedLight, partialTick);
                        poseStack.popPose();
                    }



                });


    }}

