/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.render;

/** A compact label based only on values available to the client. */
final class ESPLabelText {
    private ESPLabelText() {}

    static String formatTracked(String name, double distanceSquared, String heldItem) {
        return formatTracked(name, distanceSquared, heldItem, null, 0);
    }

    static String formatTracked(String name, double distanceSquared, String heldItem, String offHand, int armorSlots) {
        return withEquipment(format(name, distanceSquared, null), heldItem, offHand, armorSlots);
    }

    static String withEquipment(String label, String heldItem, String offHand, int armorSlots) {
        if (heldItem != null && !heldItem.isBlank()) label += " · holding " + heldItem;
        if (offHand != null && !offHand.isBlank()) label += " · offhand " + offHand;
        if (armorSlots > 0) label += " · armor slots " + Math.min(armorSlots, 4) + "/4";
        return label;
    }

    static String format(String name, double distanceSquared, Float health) {
        long distance = Math.round(Math.sqrt(Math.max(0, distanceSquared)));
        String label = name + " · " + distance + (distance == 1 ? " block" : " blocks");
        if (health != null && Float.isFinite(health)) label += " · " + Math.round(Math.max(0, health)) + " HP";
        return label;
    }
}
