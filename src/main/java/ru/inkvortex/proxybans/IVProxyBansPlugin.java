package ru.inkvortex.proxybans;

import com.google.inject.Inject;
import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.command.CommandMeta;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import org.slf4j.Logger;
import ru.inkvortex.proxybans.bot.BotManager;
import ru.inkvortex.proxybans.bot.RemoteControlService;
import ru.inkvortex.proxybans.command.ProxyBanCheckCommand;
import ru.inkvortex.proxybans.command.ProxyBanCommand;
import ru.inkvortex.proxybans.command.ProxyBanHistoryCommand;
import ru.inkvortex.proxybans.command.ProxyBanInfoCommand;
import ru.inkvortex.proxybans.command.ProxyBanIpCommand;
import ru.inkvortex.proxybans.command.ProxyBanMenuCommand;
import ru.inkvortex.proxybans.command.ProxyBanReloadCommand;
import ru.inkvortex.proxybans.command.ProxyTempBanCommand;
import ru.inkvortex.proxybans.command.ProxyTempBanIpCommand;
import ru.inkvortex.proxybans.command.ProxyUnbanCommand;
import ru.inkvortex.proxybans.command.ProxyUnbanIpCommand;
import ru.inkvortex.proxybans.config.PluginState;
import ru.inkvortex.proxybans.gui.ChestGuiService;
import ru.inkvortex.proxybans.listener.BanListener;
import ru.inkvortex.proxybans.listener.ChestGuiListener;
import ru.inkvortex.proxybans.menu.BanMenu;
import ru.inkvortex.proxybans.menu.ChestMenuService;
import ru.inkvortex.proxybans.repository.BanRepository;
import ru.inkvortex.proxybans.service.BanService;

import java.io.IOException;
import java.nio.file.Path;

public final class IVProxyBansPlugin {

    private final ProxyServer proxy;
    private final Logger logger;
    private final Path dataDirectory;
    private volatile BotManager botManager;

    @Inject
    public IVProxyBansPlugin(ProxyServer proxy, Logger logger, @DataDirectory Path dataDirectory) {
        this.proxy = proxy;
        this.logger = logger;
        this.dataDirectory = dataDirectory;
    }

    @Subscribe
    public void onProxyInitialize(ProxyInitializeEvent event) {
        PluginState state;
        BanRepository repository;
        try {
            state = new PluginState(dataDirectory);
            repository = new BanRepository(state.storagePath(), logger);
        } catch (IOException | IllegalArgumentException e) {
            logger.error("Не удалось запустить IV-ProxyBans", e);
            throw new IllegalStateException("Не удалось загрузить конфигурацию или файл банов", e);
        }
        BanService banService = new BanService(proxy, repository, state, logger);
        BanMenu banMenu = new BanMenu(banService, state);
        RemoteControlService remoteControl = new RemoteControlService(banService, state);
        ChestMenuService chestMenu = new ChestMenuService(banService, remoteControl, state, logger);
        ChestGuiService chestGui = new ChestGuiService(chestMenu, state, logger);
        proxy.getEventManager().register(this, new BanListener(banService));
        proxy.getEventManager().register(this, new ChestGuiListener(chestGui));
        CommandManager commandManager = proxy.getCommandManager();
        register(commandManager, "proxyban", new ProxyBanCommand(banService, state));
        register(commandManager, "proxytempban", new ProxyTempBanCommand(banService, state));
        register(commandManager, "proxyunban", new ProxyUnbanCommand(banService, state));
        register(commandManager, "proxybanip", new ProxyBanIpCommand(banService, state));
        register(commandManager, "proxytempbanip", new ProxyTempBanIpCommand(banService, state));
        register(commandManager, "proxyunbanip", new ProxyUnbanIpCommand(banService, state));
        register(commandManager, "proxybanreload", new ProxyBanReloadCommand(state, logger));
        register(commandManager, "proxybaninfo", new ProxyBanInfoCommand(banService, state));
        register(commandManager, "proxybanhistory", new ProxyBanHistoryCommand(banService, state));
        register(commandManager, "proxybancheck", new ProxyBanCheckCommand(banService, state));
        register(commandManager, "proxybanmenu", new ProxyBanMenuCommand(banService, banMenu, state, chestGui));
        BotManager manager = new BotManager(banService, remoteControl, state, logger);
        botManager = manager;
        manager.start();
        state.addReloadListener(manager::restart);
        logger.info("IV-ProxyBans успешно включён. Банов игроков: {}, IP: {}",
                repository.bannedPlayerNames().size(), repository.bannedAddresses().size());
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        BotManager manager = botManager;
        botManager = null;
        if (manager != null) {
            manager.close();
        }
    }

    private void register(CommandManager commandManager, String alias, SimpleCommand command) {
        CommandMeta meta = commandManager.metaBuilder(alias).plugin(this).build();
        commandManager.register(meta, command);
    }
}
