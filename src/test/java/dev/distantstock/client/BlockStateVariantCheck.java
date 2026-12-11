package dev.distantstock.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import dev.distantstock.block.RemotePackagerBlock;
import net.minecraft.SharedConstants;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.BlockStateModelLoader;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.client.resources.model.ModelState;
import net.minecraft.client.resources.model.UnbakedModel;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.neoforged.fml.loading.LoadingModList;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Blockstate checks through Minecraft's own loader, runnable with ./gradlew verifyBlockStates. */
public final class BlockStateVariantCheck {
    private static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath("distantstock", "remote_packager");

    /** What the loader hands out for a state that none of the file's keys match. */
    private static final UnbakedModel MISSING = new UnbakedModel() {
        @Override
        public Collection<ResourceLocation> getDependencies() {
            return List.of();
        }

        @Override
        public void resolveParents(Function<ResourceLocation, UnbakedModel> resolver) {
        }

        @Override
        public BakedModel bake(ModelBaker baker, Function<Material, TextureAtlasSprite> sprites,
                                ModelState state) {
            return null;
        }
    };

    /** {@code args[0]} is the mod's assets/distantstock folder. */
    public static void main(String[] args) throws Exception {
        Path file = Path.of(args[0], "blockstates", ID.getPath() + ".json");
        // Vanilla builds its content for a started game only: it reads the mod list for feature
        // flags, and its bootstrap freezes the registries. Give it an empty mod list, then open the
        // block registry again to build the packager itself.
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        StateDefinition<Block, BlockState> states = packagerStates();
        Map<ModelResourceLocation, UnbakedModel> models =
                load(JsonParser.parseString(Files.readString(file)), states, file.toString());

        for (BlockState state : states.getPossibleStates()) {
            require(modelAt(models, state) != MISSING, "no key matches " + state);
        }
        // The fluid mode picks the block entity. It must not show through the model.
        BooleanProperty mode = RemotePackagerBlock.FLUID_MODE;
        for (BlockState state : states.getPossibleStates()) {
            require(modelAt(models, state).equals(modelAt(models, state.setValue(mode, !state.getValue(mode)))),
                    "the fluid mode changes the model of " + state);
        }
        System.out.println("Blockstate checks PASSED: all " + states.getPossibleStates().size()
                + " remote packager states have a model, and both fluid modes share one.");
    }

    @SuppressWarnings("deprecation")
    private static StateDefinition<Block, BlockState> packagerStates() {
        ((MappedRegistry<Block>) BuiltInRegistries.BLOCK).unfreeze();
        return new RemotePackagerBlock(BlockBehaviour.Properties.of()).getStateDefinition();
    }

    /** Runs the loader's {@code loadBlockStateDefinitions} on one blockstate file. Nothing is baked. */
    private static Map<ModelResourceLocation, UnbakedModel> load(JsonElement json,
                                                                 StateDefinition<Block, BlockState> states,
                                                                 String source) throws Exception {
        Map<ModelResourceLocation, UnbakedModel> models = new HashMap<>();
        BlockStateModelLoader loader = new BlockStateModelLoader(
                Map.of(BlockStateModelLoader.BLOCKSTATE_LISTER.idToFile(ID),
                        List.of(new BlockStateModelLoader.LoadedJson(source, json))),
                InactiveProfiler.INSTANCE, MISSING, new BlockColors(),
                (location, model) -> models.put(location, model));
        Method method = BlockStateModelLoader.class.getDeclaredMethod(
                "loadBlockStateDefinitions", ResourceLocation.class, StateDefinition.class);
        method.setAccessible(true);
        try {
            method.invoke(loader, ID, states);
        } catch (InvocationTargetException e) {
            throw new IllegalStateException("the blockstate loader rejected the file", e.getCause());
        }
        return models;
    }

    private static UnbakedModel modelAt(Map<ModelResourceLocation, UnbakedModel> models, BlockState state) {
        return models.get(BlockModelShaper.stateToModelLocation(ID, state));
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
