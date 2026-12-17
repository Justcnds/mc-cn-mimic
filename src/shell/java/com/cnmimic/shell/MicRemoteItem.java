package com.cnmimic.shell;

import net.minecraft.class_1268;
import net.minecraft.class_1269;
import net.minecraft.class_1271;
import net.minecraft.class_1657;
import net.minecraft.class_1792;
import net.minecraft.class_1799;
import net.minecraft.class_1836;
import net.minecraft.class_1838;
import net.minecraft.class_1937;
import net.minecraft.class_2561;

import java.util.List;

/**
 * Wireless Linker Remote for binding multiple Floor Microphones into a synchronized group.
 */
public class MicRemoteItem extends class_1792 {
    public MicRemoteItem(class_1793 settings) {
        super(settings);
    }

    @Override
    public class_1271<class_1799> method_7836(class_1937 world, class_1657 user, class_1268 hand) {
        class_1799 stack = user.method_5998(hand);
        if (!MimicHubCompat.isEnabled(MimicBridge.MOD_ID)) return class_1271.method_22430(stack);
        MimicHotEngine e = MimicBridge.getEngine();
        if (e != null) return e.onRemoteUse(world, user, hand);
        return class_1271.method_22430(stack);
    }

    @Override
    public class_1269 method_7884(class_1838 ctx) {
        if (!MimicHubCompat.isEnabled(MimicBridge.MOD_ID)) return class_1269.field_5811;
        MimicHotEngine e = MimicBridge.getEngine();
        if (e != null) return e.onRemoteUseOnBlock(ctx);
        return class_1269.field_5811;
    }

    @Override
    public void method_7851(class_1799 stack, class_1937 world, List<class_2561> tooltip, class_1836 ctx) {
        super.method_7851(stack, world, tooltip, ctx);
        MimicHotEngine e = MimicBridge.getEngine();
        if (e != null) e.appendRemoteTooltip(stack, world, tooltip, ctx);
    }
}
