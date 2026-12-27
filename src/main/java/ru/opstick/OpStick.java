package ru.opstick;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantments;

import java.util.ArrayList;
import java.util.List;

public class OpStick implements ModInitializer {

    private static final String MARK = "opstick";
    private static final List<ItemEntity> DROPPED = new ArrayList<>();

    @Override
    public void onInitialize() {
        // без requires: в 26.4 своё условие там роняет сервер, права проверяем внутри
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) ->
                dispatcher.register(Commands.literal("opslot")
                        .executes(ctx -> {
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            if (!isOp(ctx.getSource().getServer(), player)) {
                                ctx.getSource().sendFailure(Component.literal("Только для операторов"));
                                return 0;
                            }
                            toggle(player);
                            return 1;
                        })));

        // выброшенная палка удаляется, чтобы её не подобрал ни игрок, ни моб
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof ItemEntity item && isStick(item.getItem())) {
                DROPPED.add(item);
            }
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            DROPPED.forEach(ItemEntity::discard);
            DROPPED.clear();

            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (isOp(server, p)) continue;
                remove(p);
                // палка в сундуке или другом окне, которое открыл обычный игрок
                for (Slot slot : p.containerMenu.slots) {
                    if (isStick(slot.getItem())) slot.set(ItemStack.EMPTY);
                }
            }
        });
    }

    private static boolean isOp(MinecraftServer server, ServerPlayer p) {
        return server.getPlayerList().isOp(p.nameAndId());
    }

    /** Достаёт палку из "слота" или убирает её обратно. */
    private static void toggle(ServerPlayer p) {
        if (remove(p)) {
            p.sendSystemMessage(Component.literal("Палка убрана в слот"));
            return;
        }
        ItemStack stick = create(p);
        if (p.getMainHandItem().isEmpty()) {
            p.setItemInHand(InteractionHand.MAIN_HAND, stick);
        } else if (!p.getInventory().add(stick)) {
            p.sendSystemMessage(Component.literal("Освободите место в инвентаре"));
        }
    }

    private static boolean remove(ServerPlayer p) {
        boolean found = false;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            if (isStick(p.getInventory().getItem(i))) {
                p.getInventory().setItem(i, ItemStack.EMPTY);
                found = true;
            }
        }
        if (isStick(p.containerMenu.getCarried())) {
            p.containerMenu.setCarried(ItemStack.EMPTY);
            found = true;
        }
        return found;
    }

    private static boolean isStick(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().getBooleanOr(MARK, false);
    }

    private static ItemStack create(ServerPlayer p) {
        ItemStack stick = new ItemStack(Items.STICK);
        var enchantments = p.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        stick.enchant(enchantments.getOrThrow(Enchantments.SHARPNESS), 100);
        stick.enchant(enchantments.getOrThrow(Enchantments.FIRE_ASPECT), 100);
        stick.enchant(enchantments.getOrThrow(Enchantments.VANISHING_CURSE), 1);

        CompoundTag tag = new CompoundTag();
        tag.putBoolean(MARK, true);
        stick.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        stick.set(DataComponents.CUSTOM_NAME, Component.literal("Палка оператора"));
        return stick;
    }
}
