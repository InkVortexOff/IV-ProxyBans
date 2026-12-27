package ru.inkvortex.proxybans.config;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public final class PluginState {

    private final Path dataDirectory;
    private final List<Runnable> reloadListeners = new CopyOnWriteArrayList<>();
    private volatile Snapshot snapshot;

    public PluginState(Path dataDirectory) throws IOException {
        this.dataDirectory = dataDirectory.toAbsolutePath().normalize();
        reload();
    }

    public synchronized void reload() throws IOException {
        PluginConfig loaded = PluginConfig.load(dataDirectory);
        loaded.storagePath();
        snapshot = new Snapshot(loaded, new Messages(loaded));
        for (Runnable listener : reloadListeners) {
            listener.run();
        }
    }

    public void addReloadListener(Runnable listener) {
        if (listener != null) {
            reloadListeners.add(listener);
        }
    }

    public PluginConfig config() {
        return snapshot.config();
    }

    public Messages messages() {
        return snapshot.messages();
    }

    public String defaultReason() {
        return snapshot.config().defaultReason();
    }

    public int maxReasonLength() {
        return snapshot.config().maxReasonLength();
    }

    public int historyLimit() {
        return snapshot.config().historyLimit();
    }

    public int menuPageSize() {
        return snapshot.config().menuPageSize();
    }

    public String consoleName() {
        return snapshot.config().consoleName();
    }

    public Path storagePath() {
        return snapshot.config().storagePath();
    }

    private record Snapshot(PluginConfig config, Messages messages) {
    }
}
