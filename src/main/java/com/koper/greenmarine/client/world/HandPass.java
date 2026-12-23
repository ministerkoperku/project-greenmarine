package com.koper.greenmarine.client.world;

import com.koper.greenmarine.api.pack.PackProgram;
import com.koper.greenmarine.client.ShaderRuntime;
import com.koper.greenmarine.mixin.HandRendererAccessor;
import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.Optional;
import java.util.OptionalDouble;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.Projection;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import org.joml.Matrix4f;

/**
 * Draws the first-person hand inside the world frame for packs with a hand program, so it receives their lighting.
 * Solid items join the opaque world before deferred passes, translucent ones follow the world's translucency.
 */
public final class HandPass {
    private static final int TRANSLUCENT_MODEL=1;
    private static RenderBuffers buffers;
    private static FeatureRenderDispatcher dispatcher;
    private static ProjectionMatrixBuffer projections;
    private static final SubmitNodeStorage SUBMITS=new SubmitNodeStorage();
    private static final Projection PROJECTION=new Projection();
    private static boolean active,translucent,handled;
    private HandPass() {}

    public static boolean owned() {
        return WorldPrograms.enabled() && ShaderRuntime.active().definition().programs().stream().anyMatch(p->p.target()==PackProgram.Target.HAND);
    }
    static PackProgram.Target target(PackProgram.Target ordinary) {return !active?ordinary:translucent?PackProgram.Target.HAND_WATER:PackProgram.Target.HAND;}
    static String variant() {return !active?"":translucent?"|hand_water":"|hand";}
    /** True once per frame in which the pack drew the hand, so the host does not draw it again. */
    public static boolean consume() {boolean drawn=handled;handled=false;return drawn;}
    public static boolean skips(ItemStack item) {return active && translucent!=translucent(item);}
    private static boolean translucent(ItemStack item) {
        return item.getItem() instanceof BlockItem block && Minecraft.getInstance().getModelManager().getBlockStateModelSet()
            .get(block.getBlock().defaultBlockState()).hasMaterialFlag(TRANSLUCENT_MODEL);
    }
    public static void renderTranslucent(GameRenderer renderer) {
        if(handled && owned())render(renderer,true);
        if(buffers!=null)buffers.endFrame();
    }

    public static void render(GameRenderer renderer,boolean translucentItems) {
        handled=true;
        var client=Minecraft.getInstance();var state=renderer.gameRenderState();var level=state.levelRenderState;
        var camera=level.cameraRenderState;var player=level.playerRenderState;var hands=player.firstPersonHandsAndItems;
        if(camera.isPanoramicMode || !player.hasPlayer || hands==null || !state.optionsRenderState.cameraType.isFirstPerson() || camera.entityRenderState.isSleeping
            || state.guiRenderState.isHudHidden || client.gameMode.getPlayerMode()==GameType.SPECTATOR)return;
        if(translucent(hands.mainHandItem)!=translucentItems && translucent(hands.offHandItem)!=translucentItems)return;
        if(dispatcher==null) {
            // The world's own prepared frame is still open here, so the hand cannot share its buffers.
            buffers=new RenderBuffers(1);
            dispatcher=new FeatureRenderDispatcher(buffers,client.getModelManager(),client.getAtlasManager(),client.font,state);
            projections=new ProjectionMatrixBuffer("GreenMarine hand");
        }
        var host=(HandRendererAccessor)renderer;var bob=new PoseStack();
        host.greenmarine$bobHurt(camera,bob);
        if(state.optionsRenderState.bobView)host.greenmarine$bobView(camera,bob);
        var window=state.windowRenderState;
        PROJECTION.setupPerspective(.05f,camera.depthFar,camera.hudFov,window.width,window.height);
        // OptiFine's MC_HAND_DEPTH convention, which packs use to recognise and undo hand depth.
        var projection=new Matrix4f().m22(.125f).m32(.4375f).mul(PROJECTION.getMatrix(new Matrix4f())).mul(bob.last().pose());
        RenderSystem.backupProjectionMatrix();
        var view=RenderSystem.getModelViewStack();view.pushMatrix().identity();
        active=true;translucent=translucentItems;
        try {
            RenderSystem.setProjectionMatrix(projections.getBuffer(projection),ProjectionType.PERSPECTIVE);
            FeatureIds.worldPass(true);
            host.greenmarine$hands().submitHandsWithItems(camera.cameraEntityPartialTicks,new PoseStack(),SUBMITS,player,hands);
            var main=renderer.mainRenderTarget();
            try(var frame=dispatcher.prepareFrame(SUBMITS);
                var pass=RenderSystem.getDevice().createCommandEncoder().createRenderPass(()->translucentItems?"GreenMarine translucent hand":"GreenMarine hand",
                    main.getColorTextureView(),Optional.empty(),main.getDepthTextureView(),OptionalDouble.empty())) {
                RenderSystem.bindDefaultUniforms(pass);
                FeatureRenderDispatcher.renderAllFeatures(pass,frame);
            }
        } finally {
            FeatureIds.worldPass(false);active=false;view.popMatrix();RenderSystem.restoreProjectionMatrix();
        }
    }
    public static void close() {
        if(dispatcher!=null)dispatcher.close();if(buffers!=null)buffers.close();if(projections!=null)projections.close();
        dispatcher=null;buffers=null;projections=null;handled=false;
    }
}
