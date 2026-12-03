package dev.shaderflight;

import java.io.IOException;
import java.util.List;

import net.fabricmc.loader.api.FabricLoader;
import net.irisshaders.iris.Iris;

final class ShaderPacks {
    record Choice(String pack) {
        String label() { return pack == null ? Lang.t("run.no_shaders") : pack; }
    }

    record State(String pack, boolean enabled) {}

    static final Choice OFF = new Choice(null);

    static String localizedLabel(String label) {
        return "Без шейдеров".equals(label) || "No shaders".equals(label) ? Lang.t("run.no_shaders") : label;
    }

    static boolean available() {
        return FabricLoader.getInstance().isModLoaded("iris");
    }

    static List<Choice> installed() throws IOException {
        return available() ? IrisAccess.installed() : List.of();
    }

    static State current() {
        return available() ? IrisAccess.current() : new State(null, false);
    }

    static void apply(State state) throws IOException {
        if (available()) {
            IrisAccess.apply(state);
        } else if (state.enabled()) {
            throw new IOException(Lang.t("run.iris_required"));
        }
    }

    static boolean active(Choice choice) {
        return available() ? IrisAccess.active(choice) : choice.pack() == null;
    }

    private static final class IrisAccess {
        static List<Choice> installed() throws IOException {
            return Iris.getShaderpacksDirectoryManager().enumerate().stream().map(Choice::new).toList();
        }

        static State current() {
            var config = Iris.getIrisConfig();
            return new State(config.getShaderPackName().orElse(null), config.areShadersEnabled());
        }

        static void apply(State state) throws IOException {
            var config = Iris.getIrisConfig();
            config.setShaderPackName(state.pack());
            config.setShadersEnabled(state.enabled());
            config.save();
            Iris.reload();
        }

        static boolean active(Choice choice) {
            if (choice.pack() == null) {
                return !Iris.getIrisConfig().areShadersEnabled() && Iris.getCurrentPack().isEmpty();
            }
            return !Iris.isFallback() && Iris.getCurrentPack().isPresent()
                && choice.pack().equals(Iris.getCurrentPackName());
        }
    }
}
