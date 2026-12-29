package me.server.myth;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.equipment.ArmorMaterial;
import net.minecraft.world.item.equipment.ArmorType;
import net.minecraft.world.item.equipment.EquipmentAssets;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class MythMod implements ModInitializer {

    private static final long REVIVE_COOLDOWN = 20 * 60 * 1000L;
    private final Map<UUID, Long> reviveReadyAt = new HashMap<>();

    private static final ArmorMaterial PHOENIX = new ArmorMaterial(
            40,
            Map.of(ArmorType.HELMET, 3, ArmorType.CHESTPLATE, 8, ArmorType.LEGGINGS, 6, ArmorType.BOOTS, 3),
            15,
            SoundEvents.ARMOR_EQUIP_NETHERITE,
            3.0f,
            0.1f,
            ItemTags.REPAIRS_NETHERITE_ARMOR,
            ResourceKey.create(EquipmentAssets.ROOT_ID, Identifier.fromNamespaceAndPath("myth", "phoenix")));

    private static Item armor(String name, ArmorType type) {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("myth", name));
        Item item = new Item(new Item.Properties().setId(key).humanoidArmor(PHOENIX, type).fireResistant());
        return Registry.register(BuiltInRegistries.ITEM, key, item);
    }

    @Override
    public void onInitialize() {
        Item helmet = armor("helmet", ArmorType.HELMET);
        Item chestplate = armor("chestplate", ArmorType.CHESTPLATE);
        Item leggings = armor("leggings", ArmorType.LEGGINGS);
        Item boots = armor("boots", ArmorType.BOOTS);

        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.COMBAT).register(tab -> {
            tab.accept(helmet);
            tab.accept(chestplate);
            tab.accept(leggings);
            tab.accept(boots);
        });

        // العنقاء: ترجع للحياة كل 20 دقيقة
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            if (!(entity instanceof ServerPlayer player)
                    || !player.getItemBySlot(EquipmentSlot.CHEST).is(chestplate)) return true;
            long now = System.currentTimeMillis();
            if (now < reviveReadyAt.getOrDefault(player.getUUID(), 0L)) return true;
            reviveReadyAt.put(player.getUUID(), now + REVIVE_COOLDOWN);
            player.setHealth(player.getMaxHealth());
            player.clearFire();
            player.displayClientMessage(Component.literal("Phoenix!"), true);
            return false;
        });
    }
}
