package com.cnmimic.shell;

import net.minecraft.class_4587;
import net.minecraft.class_4597;
import net.minecraft.class_5614;
import net.minecraft.class_827;

public class FloorMicBlockEntityRenderer implements class_827<FloorMicBlockEntity> {
    public FloorMicBlockEntityRenderer(class_5614.class_5615 ctx) {}

    @Override
    public void method_3569(FloorMicBlockEntity entity, float tickDelta,
                            class_4587 matrices, class_4597 vertexConsumers, int light, int overlay) {
        MimicHotEngine e = MimicBridge.getEngine();
        if (e != null) {
            e.renderFloorMicBlock(entity, tickDelta, matrices, vertexConsumers, light, overlay);
        }
    }
}
