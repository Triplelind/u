/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.commands.commands;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.commands.arguments.FakePlayerArgumentType;
import meteordevelopment.meteorclient.utils.entity.fakeplayer.FakePlayerEntity;
import meteordevelopment.meteorclient.utils.entity.fakeplayer.FakePlayerManager;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import net.minecraft.commands.suggestions.SuggestionContext;

public class FakePlayerCommand extends Command {
    private static final String DEFAULT_NAME = "seasnail8169";
    private static final int DEFAULT_HEALTH = 20;

    public FakePlayerCommand() {
        super("fake-player", "Manages fake players that you can use for testing.");
    }

    @Override
    public void build(LiteralArgumentBuilder<SuggestionContext> builder) {
        builder.then(literal("add")
            .executes(_ -> {
                FakePlayerManager.add(DEFAULT_NAME, DEFAULT_HEALTH, true);
                return SINGLE_SUCCESS;
            })
            .then(argument("name", StringArgumentType.word())
                .executes(context -> {
                    FakePlayerManager.add(StringArgumentType.getString(context, "name"), DEFAULT_HEALTH, true);
                    return SINGLE_SUCCESS;
                })
                .then(argument("health", IntegerArgumentType.integer(1))
                    .executes(context -> {
                        FakePlayerManager.add(StringArgumentType.getString(context, "name"), IntegerArgumentType.getInteger(context, "health"), true);
                        return SINGLE_SUCCESS;
                    })
                    .then(argument("copy-inventory", BoolArgumentType.bool())
                        .executes(context -> {
                            FakePlayerManager.add(StringArgumentType.getString(context, "name"), IntegerArgumentType.getInteger(context, "health"), BoolArgumentType.getBool(context, "copy-inventory"));
                            return SINGLE_SUCCESS;
                        })
                    )
                )
            )
        );

        builder.then(literal("remove")
            .then(argument("fp", FakePlayerArgumentType.create())
                .executes(context -> {
                    FakePlayerEntity fp = FakePlayerArgumentType.get(context);
                    if (fp == null || !FakePlayerManager.contains(fp)) {
                        error("Couldn't find a Fake Player with that name.");
                        return SINGLE_SUCCESS;
                    }

                    FakePlayerManager.remove(fp);
                    info("Removed Fake Player %s.".formatted(fp.getName().getString()));

                    return SINGLE_SUCCESS;
                })
            )
        );

        builder.then(literal("clear")
            .executes(_ -> {
                FakePlayerManager.clear();
                return SINGLE_SUCCESS;
            })
        );

        builder.then(literal("list")
            .executes(_ -> {
                info("--- Fake Players ((highlight)%s(default)) ---", FakePlayerManager.count());
                FakePlayerManager.forEach(fp -> ChatUtils.info("(highlight)%s".formatted(fp.getName().getString())));
                return SINGLE_SUCCESS;
            })
        );
    }
}
