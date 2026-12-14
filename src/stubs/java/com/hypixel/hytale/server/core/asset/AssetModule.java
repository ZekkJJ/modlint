// Compile-time stand-in for a Hytale server class, used only to build and test
// modlint-agent. It is never packed into the jar. Every signature the agent uses
// matches the API index of server 0.8.1 and 0.9.0-pre.1.1 (identical in both);
// the bodies exist only so the local test harness can run.
package com.hypixel.hytale.server.core.asset;

import com.hypixel.hytale.assetstore.AssetPack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import java.util.ArrayList;
import java.util.List;

public class AssetModule extends JavaPlugin {
    private static AssetModule instance;
    private final List<AssetPack> packs;

    private AssetModule(List<AssetPack> packs) {
        super(null);
        this.packs = new ArrayList<>(packs);
    }

    /** Harness only: null removes the module. */
    public static void harnessInstall(List<AssetPack> packs) {
        instance = packs == null ? null : new AssetModule(packs);
    }

    public static AssetModule get() { return instance; }

    public List<AssetPack> getAssetPacks() { return new ArrayList<>(packs); }
}
