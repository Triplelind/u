/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */
package meteordevelopment.meteorclient.commands.arguments;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;

import java.util.Arrays;
import java.util.concurrent.CompletableFuture;

public class DirectionArgumentType implements ArgumentType<Direction> {
    private static final DirectionArgumentType INSTANCE = new DirectionArgumentType();
    private static final DynamicCommandExceptionType INVALID = new DynamicCommandExceptionType(value -> Component.literal("Invalid direction: " + value));

    private DirectionArgumentType() {}

    public static DirectionArgumentType create() {
        return INSTANCE;
    }

    @Override
    public Direction parse(StringReader reader) throws CommandSyntaxException {
        String name = reader.readUnquotedString();
        Direction direction = Direction.byName(name);
        if (direction == null) throw INVALID.createWithContext(reader, name);
        return direction;
    }

    @Override
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
        return SuggestionContext.suggest(Arrays.stream(Direction.values()).map(Direction::getSerializedName), builder);
    }
}
