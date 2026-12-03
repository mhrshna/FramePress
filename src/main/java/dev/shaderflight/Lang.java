package dev.shaderflight;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

final class Lang {
    static String t(String key, Object... arguments) {
        return Component.translatable("shaderflight." + key, arguments).getString();
    }

    static String code() {
        Minecraft game = Minecraft.getInstance();
        return game != null && "ru_ru".equals(game.getLanguageManager().getSelected()) ? "ru" : "en";
    }
}
