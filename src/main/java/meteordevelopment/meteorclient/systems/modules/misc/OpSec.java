/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.systems.modules.misc;

import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.network.PackRequestPrivacy;

public final class OpSec extends Module {
    public OpSec() {
        super(Categories.Misc, "opsec", "Hides identifying headers from new resource-pack requests. Some servers may require them.");
        runInMainMenu = true;
    }

    @Override
    public void onActivate() { PackRequestPrivacy.setEnabled(true); }

    @Override
    public void onDeactivate() { PackRequestPrivacy.setEnabled(false); }
}
