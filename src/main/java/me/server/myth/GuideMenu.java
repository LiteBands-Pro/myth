package me.server.myth;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

import java.util.Arrays;

public class GuideMenu extends ChestMenu {
    private static final int CLOSE_SLOT = 53;

    private GuideMenu(int syncId, Inventory inventory, SimpleContainer container) {
        super(MenuType.GENERIC_9x6, syncId, inventory, container, 6);
    }

    public static void open(ServerPlayer player, Item helmet, Item chestplate, Item leggings, Item boots, Item voidSword,
                            Item soulSword, Item stormKatana) {
        SimpleContainer c = new SimpleContainer(54);
        row(c, 0, helmet,
                info("TNT Circle", "Press R", "TNT around you, it won't hurt you", "Cooldown: 60s"),
                info("Wind Burst", "Press G", "20 wind charges where you look", "Cooldown: 60s"));
        row(c, 1, chestplate,
                info("Phoenix", "Automatic", "Revive on the spot with your items", "Cooldown: 20 min"),
                info("Orbit Shields", "Press H", "3 shields, only axes break them", "Recharge: 2 min"));
        row(c, 2, leggings,
                info("Great Leap", "Press J", "Jump high and push enemies away", "Cooldown: 50s"),
                info("Safe Landing", "Automatic", "No fall damage after a leap"));
        row(c, 3, boots,
                info("Meteor Strike", "Press K", "Push enemies and call meteors", "Cooldown: 60s"),
                info("Blast Proof", "Automatic", "Your own meteors won't hurt you"));
        row(c, 4, voidSword,
                info("Nullify", "Hold the sword, press Z", "Blocks enemy abilities within 5 blocks", "30s, 10 mana + 1/s, cooldown 60s"),
                info("Void Swap", "Press V", "Swap places with what you look at", "10 mana"));
        c.setItem(4 * 9 + 3, info("Black Hole", "Hold B, aim with the mouse", "Release B to explode", "60 mana, cooldown 60s"));
        row(c, 5, soulSword,
                info("Soul Drain", "Hold the sword, press Z", "Hurt everything near you and heal", "30 mana, cooldown 30s"),
                info("Soul Guard", "Press V", "Absorption and resistance for 15s", "25 mana, cooldown 45s"));
        c.setItem(5 * 9 + 4, new ItemStack(stormKatana));
        c.setItem(5 * 9 + 5, info("Thunder Call", "Hold the katana, press Z", "Lightning on your target and nearby", "20 mana, cooldown 10s"));
        c.setItem(5 * 9 + 6, info("Storm Dash", "Press V", "Dash where you look", "10 mana, cooldown 5s"));
        c.setItem(4 * 9 + 5, info("Full Set", "Automatic", "All 4 armor pieces: Speed II + Resistance"));
        ItemStack close = new ItemStack(Items.BARRIER);
        close.set(DataComponents.CUSTOM_NAME, Component.literal("Close").withStyle(ChatFormatting.RED));
        c.setItem(CLOSE_SLOT, close);

        player.openMenu(new SimpleMenuProvider(
                (syncId, inventory, p) -> new GuideMenu(syncId, inventory, c),
                Component.literal("Myth Guide")));
    }

    private static void row(SimpleContainer c, int row, Item armor, ItemStack first, ItemStack second) {
        c.setItem(row * 9, new ItemStack(armor));
        c.setItem(row * 9 + 1, first);
        c.setItem(row * 9 + 2, second);
    }

    private static ItemStack info(String title, String... lines) {
        ItemStack pane = new ItemStack(Items.LIME_STAINED_GLASS_PANE);
        pane.set(DataComponents.CUSTOM_NAME, Component.literal(title).withStyle(ChatFormatting.GREEN));
        pane.set(DataComponents.LORE, new ItemLore(Arrays.stream(lines)
                .map(line -> (Component) Component.literal(line).withStyle(ChatFormatting.GRAY))
                .toList()));
        return pane;
    }

    // للقراءة فقط: ما تقدر تاخد والو
    @Override
    public void clicked(int slot, int button, ClickType type, Player player) {
        if (slot == CLOSE_SLOT && player instanceof ServerPlayer serverPlayer) {
            serverPlayer.closeContainer();
            return;
        }
        sendAllDataToRemote();
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slot) {
        return ItemStack.EMPTY;
    }
}
