// Modified 2026-12-29: Moved to org.teamenao.player.
package org.teamenao.player;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** Prepare a local KRKR font before starting either a new or an existing installation. */
public final class GameFont {
    public static final String ASSET = "DroidSansFallback.ttf";

    @FunctionalInterface
    public interface Source {
        InputStream open() throws IOException;
    }

    public static String prepare(File directory, Source source) throws IOException {
        for (String ext : new String[]{"ttf", "ttc", "otf", "otc"}) {
            File font = new File(directory, "default." + ext);
            if (font.isFile() && font.length() > 0) {
                return "已有 " + font.getName() + " (" + font.length() + " bytes)";
            }
        }
        File dest = new File(directory, "default.ttf");
        File temp = File.createTempFile(".teacup-font-", ".tmp", directory);
        try {
            try (InputStream in = source.open()) {
                long copied = Files.copy(in, temp.toPath(), StandardCopyOption.REPLACE_EXISTING);
                if (copied == 0) throw new IOException("内置字体为空");
            }
            // Never overwrite an existing file. AssetManager is the second lookup path.
            Files.move(temp.toPath(), dest.toPath());
            return "已补充 default.ttf (" + dest.length() + " bytes)";
        } finally {
            Files.deleteIfExists(temp.toPath());
        }
    }

    private GameFont() {}
}
