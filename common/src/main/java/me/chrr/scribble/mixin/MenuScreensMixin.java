package me.chrr.scribble.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import me.chrr.scribble.Scribble;
import me.chrr.scribble.screen.ScribbleLecternScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.core.WritableRegistry;
import net.minecraft.world.inventory.LecternMenu;
import net.minecraft.world.inventory.MenuType;
import org.jspecify.annotations.NullMarked;
import org.spongepowered.asm.mixin.Mixin;

@NullMarked
@Mixin(MenuScreens.class)
public abstract class MenuScreensMixin {
    @SuppressWarnings({"rawtypes", "unchecked"})
    @WrapMethod(method = "register")
    private static void overrideLecternScreen(WritableRegistry<MenuScreens.ScreenConstructor<?, ?>> registry, MenuType<LecternMenu> type, MenuScreens.ScreenConstructor factory, Operation<Void> original) {
        if (type == MenuType.LECTERN) {
            original.call(registry, type, (MenuScreens.ScreenConstructor) (menu, inventory, title) -> {
                Minecraft minecraft = Minecraft.getInstance();
                if (!minecraft.hasShiftDown() || !Scribble.CONFIG.openVanillaBookScreenOnShift.get()) {
                    return new ScribbleLecternScreen((LecternMenu) menu);
                } else {
                    return factory.create(menu, inventory, title);
                }
            });
        } else {
            original.call(registry, type, factory);
        }
    }
}
