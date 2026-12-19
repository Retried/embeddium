package me.jellysquid.mods.sodium.client.compatibility.environment.probe;

import org.jetbrains.annotations.NotNull;

public interface GraphicsAdapterInfo {
    @NotNull GraphicsAdapterVendor vendor();

    @NotNull String name();

    record LinuxPciAdapterInfo(
            @NotNull GraphicsAdapterVendor vendor,
            @NotNull String name,

            String pciVendorId,
            String pciDeviceId,

            // Only provided by the NVIDIA kernel module, "unknown" otherwise
            String driverVersion
    ) implements GraphicsAdapterInfo {

    }

    /**
     * Adapter information returned by OSHI, used on platforms without a dedicated probe (or when it fails).
     */
    record GenericAdapterInfo(
            @NotNull GraphicsAdapterVendor vendor,
            @NotNull String name,
            String version
    ) implements GraphicsAdapterInfo {

    }
}
