package me.TreeOfSelf.PandaRecordableDiscs;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.NonNullList;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

/**
 * Like copying a written book: one recorded disc plus any number of blank discs gives that many copies, and the
 * recorded disc stays in the grid.
 */
public class DiscCopyRecipe extends CustomRecipe {
    public static final DiscCopyRecipe INSTANCE = new DiscCopyRecipe();
    public static final RecipeSerializer<DiscCopyRecipe> SERIALIZER = new RecipeSerializer<>(MapCodec.unit(INSTANCE), StreamCodec.unit(INSTANCE));

    @Override
    public boolean matches(CraftingInput input, Level level) {
        return count(input) > 0;
    }

    // Number of blank discs next to exactly one recorded disc, or 0 if the grid holds anything else
    private static int count(CraftingInput input) {
        int blanks = 0;
        boolean source = false;
        for (int slot = 0; slot < input.size(); slot++) {
            ItemStack stack = input.getItem(slot);
            if (stack.isEmpty()) {
                continue;
            }
            DiscItem.State state = DiscItem.state(stack);
            if (state == DiscItem.State.BLANK) {
                blanks++;
            } else if (state == DiscItem.State.RECORDED && !source) {
                source = true;
            } else {
                return 0;
            }
        }
        return source ? blanks : 0;
    }

    @Override
    public ItemStack assemble(CraftingInput input) {
        int blanks = count(input);
        if (blanks == 0) {
            return ItemStack.EMPTY;
        }
        for (int slot = 0; slot < input.size(); slot++) {
            ItemStack stack = input.getItem(slot);
            if (DiscItem.state(stack) == DiscItem.State.RECORDED) {
                // Discs stack to 1: one copy per craft, the other blanks stay in the grid for the next one
                return stack.copyWithCount(1);
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {
        NonNullList<ItemStack> result = NonNullList.withSize(input.size(), ItemStack.EMPTY);
        boolean usedBlank = false;
        for (int slot = 0; slot < input.size(); slot++) {
            ItemStack stack = input.getItem(slot);
            DiscItem.State state = DiscItem.state(stack);
            if (state == DiscItem.State.RECORDED) {
                result.set(slot, stack.copyWithCount(1));
            } else if (state == DiscItem.State.BLANK) {
                if (usedBlank) {
                    result.set(slot, stack.copyWithCount(1));
                }
                usedBlank = true;
            }
        }
        return result;
    }

    @Override
    public RecipeSerializer<DiscCopyRecipe> getSerializer() {
        return SERIALIZER;
    }
}
