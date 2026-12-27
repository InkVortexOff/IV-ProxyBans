package ru.inkvortex.proxybans.command;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;
import ru.inkvortex.proxybans.config.PluginState;
import ru.inkvortex.proxybans.gui.ChestGuiService;
import ru.inkvortex.proxybans.menu.BanMenu;
import ru.inkvortex.proxybans.service.BanService;
import ru.inkvortex.proxybans.util.CommandUtil;
import ru.inkvortex.proxybans.util.PermissionNodes;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class ProxyBanMenuCommand implements SimpleCommand {

    private final BanService banService;
    private final BanMenu menu;
    private final PluginState state;
    private final ChestGuiService chestGui;

    public ProxyBanMenuCommand(BanService banService, BanMenu menu, PluginState state, ChestGuiService chestGui) {
        this.banService = banService;
        this.menu = menu;
        this.state = state;
        this.chestGui = chestGui;
    }

    @Override
    public void execute(Invocation invocation) {
        CommandSource source = invocation.source();
        if (!canUse(source)) {
            state.messages().send(source, "no-permission");
            return;
        }
        String[] args = invocation.arguments();
        Player player = source instanceof Player value ? value : null;
        if (args.length == 0) {
            if (player != null && chestGui != null && chestGui.openMain(player)) {
                return;
            }
            menu.openMain(source);
            return;
        }
        String section = args[0].toLowerCase(Locale.ROOT);
        if (!BanMenu.sections().contains(section)) {
            state.messages().send(source, "menu-usage");
            return;
        }
        int page = 1;
        if (args.length >= 2) {
            try {
                page = Integer.parseInt(args[1]);
            } catch (NumberFormatException e) {
                page = 1;
            }
        }
        if (player != null && chestGui != null && chestGui.openSection(player, section, page)) {
            return;
        }
        menu.openSection(source, section, page);
    }

    @Override
    public List<String> suggest(Invocation invocation) {
        if (!canUse(invocation.source())) {
            return List.of();
        }
        String[] args = invocation.arguments();
        if (args.length == 1) {
            return CommandUtil.filterByPrefix(BanMenu.sections(), args[0]);
        }
        String section = args[0].toLowerCase(Locale.ROOT);
        if (!BanMenu.sections().contains(section)) {
            return List.of();
        }
        int pages = Math.min(menu.pageCount(section), 20);
        List<String> numbers = new ArrayList<>();
        for (int i = 1; i <= pages; i++) {
            numbers.add(String.valueOf(i));
        }
        String prefix = args.length >= 2 ? args[1] : "";
        return CommandUtil.filterByPrefix(numbers, prefix);
    }

    private boolean canUse(CommandSource source) {
        return source.hasPermission(PermissionNodes.ADMIN) || source.hasPermission(PermissionNodes.COMMAND_PROXYBANMENU);
    }
}
