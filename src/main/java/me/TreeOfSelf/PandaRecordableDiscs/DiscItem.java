package me.TreeOfSelf.PandaRecordableDiscs;

import eu.pb4.polymer.core.api.item.PolymerItem;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.stats.Stats;
import net.minecraft.util.Prediction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.JukeboxPlayable;
import net.minecraft.world.item.JukeboxSong;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.JukeboxBlock;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

// Blank, recording or recorded, kept in custom data so the item never changes
public class DiscItem extends Item implements PolymerItem {
    private static final String TAG = "panda_recordable_disc";
    private static final String STATE_RECORDING = "recording";
    private static final String STATE_RECORDED = "recorded";

    public enum State { BLANK, RECORDING, RECORDED }

    public DiscItem(Properties properties) {
        super(properties);
    }

    private static CompoundTag data(ItemStack stack) {
        CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
        return custom == null ? new CompoundTag() : custom.copyTag().getCompoundOrEmpty(TAG);
    }

    public static boolean is(ItemStack stack) {
        return stack.getItem() instanceof DiscItem;
    }

    public static State state(ItemStack stack) {
        if (!is(stack)) {
            return null;
        }
        return switch (data(stack).getStringOr("state", "")) {
            case STATE_RECORDING -> State.RECORDING;
            case STATE_RECORDED -> State.RECORDED;
            default -> State.BLANK;
        };
    }

    public static @Nullable UUID id(ItemStack stack) {
        String id = data(stack).getStringOr("id", "");
        try {
            return id.isEmpty() ? null : UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static int lengthTicks(ItemStack stack) {
        return data(stack).getIntOr("ticks", 0);
    }

    public static Item skin(ItemStack stack) {
        Identifier id = Identifier.tryParse(data(stack).getStringOr("skin", ""));
        Item item = id == null ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
        return item == null || item == Items.AIR ? Items.MUSIC_DISC_STAL : item;
    }

    // What the jukebox itself plays: silent, as long as the recording, with the comparator output of the disc it looks like
    public static JukeboxSong song(ItemStack stack) {
        JukeboxPlayable look = skin(stack).components().get(DataComponents.JUKEBOX_PLAYABLE);
        int comparator = look == null ? 15 : look.song().value().comparatorOutput();
        return new JukeboxSong(Holder.direct(SoundEvent.createVariableRangeEvent(Identifier.withDefaultNamespace("intentionally_empty"))), stack.getHoverName(), lengthTicks(stack) / 20.0F, comparator);
    }

    public static boolean hasSkin(ItemStack stack) {
        return !data(stack).getStringOr("skin", "").isEmpty();
    }

    public static void setSkin(ItemStack stack, Item skin) {
        CompoundTag tag = data(stack);
        tag.putString("skin", BuiltInRegistries.ITEM.getKey(skin).toString());
        setData(stack, tag);
    }

    public static String author(ItemStack stack) {
        return data(stack).getStringOr("by", "");
    }

    private static void setData(ItemStack stack, @Nullable CompoundTag tag) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, root -> {
            if (tag == null) {
                root.remove(TAG);
            } else {
                root.put(TAG, tag);
            }
        });
    }

    public static void setBlank(ItemStack stack) {
        setData(stack, null);
    }

    public static void setRecording(ItemStack stack, UUID id) {
        CompoundTag tag = new CompoundTag();
        tag.putString("state", STATE_RECORDING);
        tag.putString("id", id.toString());
        setData(stack, tag);
    }

    public static void setRecorded(ItemStack stack, UUID id, String author, int lengthTicks) {
        CompoundTag tag = new CompoundTag();
        tag.putString("state", STATE_RECORDED);
        tag.putString("id", id.toString());
        tag.putString("by", author);
        tag.putInt("ticks", lengthTicks);
        setData(stack, tag);
    }

    // A disc left in "recording" whose session is over becomes recorded, or blank if no file exists
    public static void settle(ItemStack stack) {
        if (state(stack) != State.RECORDING) {
            return;
        }
        UUID id = id(stack);
        if (id != null && Recorder.isActive(id)) {
            return;
        }
        Recording.Header header = id == null ? null : RecordingStore.header(id);
        if (header == null) {
            setBlank(stack);
        } else {
            setRecorded(stack, id, header.author(), header.lengthTicks());
        }
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.PASS;
        }
        ItemStack stack = player.getItemInHand(hand);
        settle(stack);
        switch (state(stack)) {
            case BLANK -> {
                if (Recorder.sessionOf(serverPlayer) != null) {
                    serverPlayer.sendOverlayMessage(Component.literal("Already recording on another disc").withStyle(ChatFormatting.RED));
                    return InteractionResult.FAIL;
                }
                if (stack.getCount() > 1) {
                    // Only one disc of a stack records: the rest go back to the inventory
                    ItemStack rest = stack.copyWithCount(stack.getCount() - 1);
                    stack.setCount(1);
                    Recorder.start(serverPlayer, stack);
                    serverPlayer.getInventory().placeItemBackInInventory(rest, Prediction.SERVER_ONLY);
                } else {
                    Recorder.start(serverPlayer, stack);
                }
                return InteractionResult.SUCCESS;
            }
            case RECORDING -> {
                Recorder.Session session = Recorder.get(id(stack));
                if (session != null) {
                    Recorder.stop(session);
                }
                // Changed in place: resend so the client doesn't keep the blank disc
                serverPlayer.inventoryMenu.sendAllDataToRemote();
                if (state(stack) == State.RECORDED) {
                    SkinMenu.openSoon(serverPlayer, stack);
                }
                return InteractionResult.SUCCESS;
            }
            default -> {
                return InteractionResult.PASS;
            }
        }
    }

    // A jukebox refuses items without a vanilla song, then hands the click to the item: insert recorded discs here
    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        BlockState state = level.getBlockState(pos);
        if (!state.is(Blocks.JUKEBOX)) {
            return InteractionResult.PASS;
        }
        ItemStack stack = context.getItemInHand();
        settle(stack);
        if (state(stack) != State.RECORDED || state.getValue(JukeboxBlock.HAS_RECORD)) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof JukeboxBlockEntity jukebox) {
            Player player = context.getPlayer();
            ItemStack inserted = stack.consumeAndReturn(1, player);
            jukebox.setTheItem(inserted);
            level.gameEvent(GameEvent.BLOCK_CHANGE, pos, GameEvent.Context.of(player, state));
            if (player != null) {
                player.awardStat(Stats.PLAY_RECORD);
            }
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void inventoryTick(ItemStack stack, ServerLevel level, Entity owner, @Nullable EquipmentSlot slot) {
        if (state(stack) != State.RECORDING) {
            return;
        }
        Recorder.Session session = Recorder.get(id(stack));
        if (session == null) {
            settle(stack);
        } else if (owner.getUUID().equals(session.playerId)) {
            session.seen(level.getServer().getTickCount());
        } else {
            // The recording follows the player who started it
            Recorder.stop(session);
            settle(stack);
        }
    }

    public static String formatLength(int ticks) {
        int seconds = ticks / 20;
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }

    @Override
    public Component getName(ItemStack stack) {
        return switch (state(stack)) {
            case RECORDED -> Component.literal("Recorded Music Disc");
            case RECORDING -> Component.literal("Blank Music Disc (Recording)");
            default -> Component.literal("Blank Music Disc");
        };
    }

    @Override
    public Item getPolymerItem(ItemStack stack, PacketContext context) {
        return state(stack) == State.RECORDED ? skin(stack) : Items.MUSIC_DISC_STRAD;
    }

    @Override
    public Identifier getPolymerItemModel(ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
        return BuiltInRegistries.ITEM.getKey(getPolymerItem(stack, context));
    }

    // Polymer sets the client's glint from this after modifyBasePolymerItemStack
    @Override
    public boolean isFoil(ItemStack stack) {
        return state(stack) == State.RECORDING || super.isFoil(stack);
    }

    @Override
    public void modifyBasePolymerItemStack(ItemStack out, ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
        // No vanilla song: the client would show its title and could predict playing it
        out.remove(DataComponents.JUKEBOX_PLAYABLE);
    }

    // Polymer turns this tooltip into the client lore; the disc's own lore stays under these lines
    @Override
    public void modifyClientTooltip(List<Component> tooltip, ItemStack stack, @Nullable PacketContext context) {
        State state = state(stack);
        List<Component> lines = new ArrayList<>();
        if (state == State.RECORDED) {
            String author = author(stack);
            if (!author.isEmpty()) {
                lines.add(Component.literal("Recorded by " + author).withStyle(ChatFormatting.GRAY));
            }
            lines.add(Component.literal("Length " + formatLength(lengthTicks(stack))).withStyle(ChatFormatting.GRAY));
        } else if (state == State.RECORDING) {
            lines.add(Component.literal("Use again to stop recording").withStyle(ChatFormatting.GRAY));
        } else {
            lines.add(Component.literal("Use to record the sounds around you").withStyle(ChatFormatting.GRAY));
        }
        tooltip.addAll(0, lines);
        while (tooltip.size() > ItemLore.MAX_LINES) {
            tooltip.removeLast();
        }
    }
}
