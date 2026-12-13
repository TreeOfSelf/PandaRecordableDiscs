package me.TreeOfSelf.PandaRecordableDiscs;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PandaRecordableDiscs implements ModInitializer {
    public static final String MOD_ID = "panda-recordable-discs";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    public static DiscItem DISC;

    @Override
    public void onInitialize() {
        DiscConfig.load();

        Identifier discId = Identifier.fromNamespaceAndPath(MOD_ID, "music_disc");
        DISC = Registry.register(BuiltInRegistries.ITEM, discId, new DiscItem(new Item.Properties()
            .setId(ResourceKey.create(Registries.ITEM, discId))
            .stacksTo(16)
            .rarity(Rarity.UNCOMMON)));
        Registry.register(BuiltInRegistries.RECIPE_SERIALIZER, Identifier.fromNamespaceAndPath(MOD_ID, "disc_copying"), DiscCopyRecipe.SERIALIZER);

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            RecordingStore.start(server);
            Recorder.start(server);
        });
        // Before vanilla saves the players, so discs still in their inventories become recorded discs
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            Recorder.stopAll();
            Playback.stopAll();
            RecordingStore.stop();
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            Recorder.tick(server);
            Playback.tick(server);
            SkinMenu.tick(server);
        });
    }
}
