package me.TreeOfSelf.PandaRecordableDiscs;

import eu.pb4.sgui.api.elements.GuiElementBuilder;
import eu.pb4.sgui.api.gui.SimpleGui;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;

/**
 * Pick which vanilla disc a recorded disc looks like. Opens when a recording is stopped, and on sneak + use.
 */
public class SkinMenu {
    private static final List<MenuType<?>> ROWS = List.of(MenuType.GENERIC_9x1, MenuType.GENERIC_9x2, MenuType.GENERIC_9x3,
        MenuType.GENERIC_9x4, MenuType.GENERIC_9x5, MenuType.GENERIC_9x6);

    // Every vanilla item that plays in a jukebox, in registry order
    public static List<Item> designs() {
        List<Item> designs = new ArrayList<>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (!(item instanceof DiscItem) && new ItemStack(item).has(DataComponents.JUKEBOX_PLAYABLE)) {
                designs.add(item);
            }
        }
        return designs;
    }

    // music_disc_lava_chicken -> Lava Chicken
    private static String designName(Item item) {
        String path = BuiltInRegistries.ITEM.getKey(item).getPath().replace("music_disc_", "");
        StringBuilder name = new StringBuilder();
        for (String word : path.split("_")) {
            if (!word.isEmpty()) {
                name.append(name.isEmpty() ? "" : " ").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
            }
        }
        return name.toString();
    }

    /**
     * Opens a few ticks later: opened in the same tick as the click that stopped the recording, a held or repeated
     * right-click lands on a design straight away.
     */
    public static void openSoon(ServerPlayer player, ItemStack disc) {
        int at = player.level().getServer().getTickCount() + 5;
        PENDING.add(new Pending(player, disc, at));
    }

    private record Pending(ServerPlayer player, ItemStack disc, int at) {
    }

    private static final List<Pending> PENDING = new ArrayList<>();

    public static void tick(net.minecraft.server.MinecraftServer server) {
        if (PENDING.isEmpty()) {
            return;
        }
        int tick = server.getTickCount();
        for (Pending pending : new ArrayList<>(PENDING)) {
            if (tick >= pending.at()) {
                PENDING.remove(pending);
                if (!pending.player().isRemoved() && holds(pending.player(), pending.disc())) {
                    open(pending.player(), pending.disc());
                }
            }
        }
    }

    public static void open(ServerPlayer player, ItemStack disc) {
        List<Item> designs = designs();
        if (designs.isEmpty()) {
            return;
        }
        int rows = Math.min(ROWS.size(), (designs.size() + 8) / 9);
        SimpleGui gui = new SimpleGui(ROWS.get(rows - 1), player, false);
        gui.setTitle(Component.literal("Pick a disc design"));
        Item current = DiscItem.skin(disc);
        for (int i = 0; i < Math.min(designs.size(), rows * 9); i++) {
            Item design = designs.get(i);
            ItemStack icon = new ItemStack(design);
            icon.remove(DataComponents.JUKEBOX_PLAYABLE);
            icon.set(DataComponents.ITEM_NAME, Component.literal(designName(design)));
            icon.set(DataComponents.LORE, new ItemLore(List.of(Component.literal(design == current ? "Current design" : "Click to use this design")
                .withStyle(s -> s.withColor(ChatFormatting.GRAY).withItalic(false)))));
            if (design == current) {
                icon.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            }
            gui.setSlot(i, new GuiElementBuilder(icon).setCallback((index, type, action, g) -> {
                // The disc may have been moved or dropped while the menu was open: only change it if it's still theirs
                if (holds(player, disc) && DiscItem.state(disc) == DiscItem.State.RECORDED) {
                    DiscItem.setSkin(disc, design);
                    PandaRecordableDiscs.LOGGER.info("{} set disc {} to the {} design", player.getGameProfile().name(), DiscItem.id(disc),
                        BuiltInRegistries.ITEM.getKey(design));
                }
                g.close();
                // The menu covered the inventory, so send it whole: the client must not keep showing the old design
                player.inventoryMenu.sendAllDataToRemote();
            }).build());
        }
        gui.open();
    }

    private static boolean holds(ServerPlayer player, ItemStack disc) {
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (inventory.getItem(i) == disc) {
                return true;
            }
        }
        return false;
    }
}
