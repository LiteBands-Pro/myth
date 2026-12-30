package me.server.myth;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.resources.Identifier;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.base.GeoRenderState;

public class GuardianRenderer<R extends LivingEntityRenderState & GeoRenderState>
        extends GeoEntityRenderer<MythGuardian, R> {
    public GuardianRenderer(EntityRendererProvider.Context context, String name) {
        super(context, new DefaultedEntityGeoModel<>(Identifier.fromNamespaceAndPath("myth", name)));
    }
}
