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

    public static void open(ServerPlayer player, Item helmet, Item chestplate, Item leggings, Item boots, Item voidSword, Item soulSword, Item stormKatana) {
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
                info("Void: Nullify", "Right click", "Blocks enemy abilities within 5 blocks", "30s, 10 mana + 1/s"),
                info("Void Swap", "Tap Shift", "Swap places with what you look at", "10 mana"));
        c.setItem(4 * 9 + 3, info("Black Hole", "Shift + Right click", "Keep Shift held, aim with the mouse", "Release to explode, 60 mana"));
        row(c, 5, soulSword,
                info("Soul Mode", "Right click: homing soul", "Shift + Right click: warriors (5 souls)", "Kill to collect souls"),
                info("Beast Mode", "Hold Shift 5s to switch", "Tap Shift: change beast", "Right click: summon / ride / merge"));
        c.setItem(5 * 9 + 3, info("Nature Mode", "Right click: two spirits", "Shift + Right click: roots", "Tap Shift, then Shift + Right click: heal"));
        c.setItem(5 * 9 + 4, info("Lightning Mode", "Hold Shift 5s to switch", "Double tap Shift: golem", "Shift + Right click in rain: DOMAIN"));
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
