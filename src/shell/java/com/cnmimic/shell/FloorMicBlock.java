package com.cnmimic.shell;

import net.minecraft.class_1268;
import net.minecraft.class_1269;
import net.minecraft.class_1657;
import net.minecraft.class_1750;
import net.minecraft.class_1922;
import net.minecraft.class_1937;
import net.minecraft.class_2248;
import net.minecraft.class_2338;
import net.minecraft.class_2343;
import net.minecraft.class_2350;
import net.minecraft.class_2383;
import net.minecraft.class_2464;
import net.minecraft.class_2586;
import net.minecraft.class_265;
import net.minecraft.class_2680;
import net.minecraft.class_2689;
import net.minecraft.class_2753;
import net.minecraft.class_3726;
import net.minecraft.class_3965;
import net.minecraft.class_4970;

/**
 * Placeable MC-Style Stage Floor Microphone Block.
 */
public class FloorMicBlock extends class_2248 implements class_2343 {
    public static final class_2753 FACING = class_2383.field_11177;

    private static final class_265 SHAPE = class_2248.method_9541(3.5, 0.0, 3.5, 12.5, 24.0, 12.5);

    public FloorMicBlock(class_4970.class_2251 settings) {
        super(settings);
        this.method_9590(this.field_10647.method_11664().method_11657(FACING, class_2350.field_11043));
    }

    @Override
    protected void method_9515(class_2689.class_2690<class_2248, class_2680> builder) {
        builder.method_11667(FACING);
    }

    @Override
    public class_2680 method_9605(class_1750 ctx) {
        return this.method_9564().method_11657(FACING, ctx.method_8042().method_10153());
    }

    @Override
    public class_265 method_9530(class_2680 state, class_1922 world, class_2338 pos, class_3726 context) {
        return SHAPE;
    }

    @Override
    public class_2464 method_9604(class_2680 state) {
        return class_2464.field_11455; // Rendered via FloorMicBlockEntityRenderer (Blender 3D model + floating score)
    }

    @Override
    public class_2586 method_10123(class_2338 pos, class_2680 state) {
        return new FloorMicBlockEntity(pos, state);
    }

    @Override
    public class_1269 method_9534(class_2680 state, class_1937 world, class_2338 pos,
                                  class_1657 player, class_1268 hand, class_3965 hit) {
        if (!MimicHubCompat.isEnabled(MimicBridge.MOD_ID)) return class_1269.field_5811;
        // If holding Mic Remote, let MicRemoteItem.useOnBlock handle linking/unlinking!
        if (player.method_5998(hand).method_7909() == MimicBridge.ITEM_MIC_REMOTE) {
            return class_1269.field_5811;
        }
        MimicHotEngine e = MimicBridge.getEngine();
        if (e != null) {
            return e.onFloorMicUse(state, world, pos, player, hand);
        }
        return class_1269.field_5811;
    }

    @Override
    public class_2680 method_9576(class_1937 world, class_2338 pos, class_2680 state, class_1657 player) {
        if (!world.field_9236) {
            MimicHotEngine e = MimicBridge.getEngine();
            if (e != null) e.onFloorMicBreak(world, pos, state, player);
        }
        return super.method_9576(world, pos, state, player);
    }
}
