package me.jellysquid.mods.sodium.client.compatibility.environment.probe;

import me.jellysquid.mods.sodium.client.compatibility.environment.OSInfo;
import me.jellysquid.mods.sodium.client.platform.windows.api.d3dkmt.D3DKMT;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import oshi.SystemInfo;
import oshi.util.ExecutingCommand;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

import static me.jellysquid.mods.sodium.client.SodiumClientMod.MODNAME;

public class GraphicsAdapterProbe {
    private static final Logger LOGGER = LoggerFactory.getLogger(MODNAME + "-GraphicsAdapterProbe");

    private static List<? extends GraphicsAdapterInfo> ADAPTERS;

    public static void findAdapters() {
        LOGGER.info("Searching for graphics cards...");

        // We rely on separate detection logic for Linux because Oshi fails to find GPUs without
        // display outputs, and we can also retrieve the driver version for NVIDIA GPUs this way.
        List<? extends GraphicsAdapterInfo> results;

        try {
            results = switch (OSInfo.getOS()) {
                case LINUX -> findAdaptersLinux();
                case WINDOWS -> findAdaptersWindows();
                default -> findAdaptersCrossPlatform();
            };
        } catch (Throwable t) {
            LOGGER.error("Failed to find graphics adapters!", t);
            ADAPTERS = Collections.emptyList();
            return;
        }

        if (results.isEmpty()) {
            LOGGER.warn("No graphics cards were found. Either you have no hardware devices supporting 3D acceleration, or " +
                    "something has gone terribly wrong!");
        }

        for (var adapter : results) {
            LOGGER.info("Found graphics adapter: {}", adapter);
        }

        ADAPTERS = results;
    }

    /**
     * On Windows, the adapters are queried from the kernel-mode display driver interface (D3DKMT), which is
     * much faster than going through WMI (as OSHI does) and also tells us which OpenGL driver (ICD) is used by
     * each adapter. If D3DKMT is unavailable or fails, we fall back to OSHI.
     */
    private static List<? extends GraphicsAdapterInfo> findAdaptersWindows() {
        try {
            var adapters = D3DKMT.findGraphicsAdapters();

            if (!adapters.isEmpty()) {
                return adapters;
            }

            LOGGER.warn("D3DKMT did not return any graphics adapters, falling back to OSHI");
        } catch (Throwable t) {
            LOGGER.warn("Failed to query graphics adapters through D3DKMT, falling back to OSHI", t);
        }

        return findAdaptersCrossPlatform();
    }

    public static List<GraphicsAdapterInfo.GenericAdapterInfo> findAdaptersCrossPlatform() {
        var systemInfo = new SystemInfo();
        var hardwareInfo = systemInfo.getHardware();

        var results = new ArrayList<GraphicsAdapterInfo.GenericAdapterInfo>();

        for (var graphicsCard : hardwareInfo.getGraphicsCards()) {
            GraphicsAdapterVendor vendor = GraphicsAdapterVendor.identifyVendorFromString(graphicsCard.getVendor());
            String name = graphicsCard.getName();
            String versionInfo = graphicsCard.getVersionInfo();

            results.add(new GraphicsAdapterInfo.GenericAdapterInfo(vendor, name, versionInfo));
        }

        return results;
    }

    private static List<GraphicsAdapterInfo.LinuxPciAdapterInfo> findAdaptersLinux() {
        var results = new ArrayList<GraphicsAdapterInfo.LinuxPciAdapterInfo>();

        try (var devices = Files.list(Path.of("/sys/bus/pci/devices/"))) {
            Iterable<Path> devicesIter = devices::iterator;

            for (var devicePath : devicesIter) {
                // 0x030000 = VGA compatible controller
                // 0x030200 = 3D controller (GPUs with no inputs attached, e.g. hybrid graphics laptops)
                var deviceClass = Files.readString(devicePath.resolve("class")).trim();
                if (!deviceClass.equals("0x030000") && !deviceClass.equals("0x030200")) {
                    continue;
                }

                var deviceVendor = Files.readString(devicePath.resolve("vendor")).trim();
                GraphicsAdapterVendor vendor = GraphicsAdapterVendor.fromPciVendorId(deviceVendor);

                // The Linux kernel doesn't provide a way to get the device name, so we need to use lspci,
                // since it comes with a list of known device names mapped to device IDs.
                var deviceId = Files.readString(devicePath.resolve("device")).trim();
                var name = ExecutingCommand // See `man lspci` for more information
                        .runNative("lspci -vmm -d " + deviceVendor.substring(2) + ":" + deviceId.substring(2))
                        .stream()
                        .filter(line -> line.startsWith("Device:"))
                        .map(line -> line.substring("Device:".length()).trim())
                        .findFirst()
                        .orElse("unknown");

                // This works for the NVIDIA driver, not for i915/amdgpu/etc. though (for obvious reasons).
                var versionInfo = "unknown";
                try {
                    versionInfo = Files.readString(devicePath.resolve("driver/module/version")).trim();
                } catch (IOException ignored) {}

                results.add(new GraphicsAdapterInfo.LinuxPciAdapterInfo(vendor, name, deviceVendor, deviceId, versionInfo));
            }
        } catch (IOException ignored) {}

        return results;
    }

    public static Collection<? extends GraphicsAdapterInfo> getAdapters() {
        if (ADAPTERS == null) {
            LOGGER.error("Graphics adapters not probed yet; returning an empty list.");
            return Collections.emptyList();
        }

        return ADAPTERS;
    }
}
