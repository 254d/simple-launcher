package jp.launcher;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class WindowsShortcutResolver {
    private WindowsShortcutResolver() {
    }

    static String resolveTarget(File shortcut) {
        try {
            byte[] data = Files.readAllBytes(shortcut.toPath());
            if (data.length < 76)
                return null;

            String environmentTarget = readEnvironmentVariableDataBlock(data);
            if (environmentTarget != null) {
                String expanded = expandWindowsEnvironmentVariables(environmentTarget);
                if (expanded != null)
                    return expanded;
            }

            int linkFlags = readUInt32(data, 20);
            int position = 76;
            if ((linkFlags & 0x1) != 0) {
                if (position + 2 > data.length)
                    return null;
                int idListSize = readUInt16(data, position);
                position += 2 + idListSize;
            }
            if ((linkFlags & 0x2) == 0 || position + 24 > data.length)
                return null;

            int linkInfoSize = readUInt32(data, position);
            int linkInfoHeaderSize = readUInt32(data, position + 4);
            int linkInfoFlags = readUInt32(data, position + 8);
            int linkInfoEnd = Math.min(data.length, position + linkInfoSize);

            if ((linkInfoFlags & 0x1) != 0) {
                int localBasePathOffset = readUInt32(data, position + 16);
                int commonPathSuffixOffset = readUInt32(data, position + 24);

                String basePath = null;
                if (linkInfoHeaderSize >= 0x24) {
                    int unicodeOffset = readUInt32(data, position + 28);
                    if (unicodeOffset != 0)
                        basePath = readNullTerminatedUnicode(data, position + unicodeOffset);
                }
                if (basePath == null)
                    basePath = readNullTerminatedAscii(data, position + localBasePathOffset);

                String suffix = null;
                if (linkInfoHeaderSize >= 0x24) {
                    int unicodeSuffixOffset = readUInt32(data, position + 32);
                    if (unicodeSuffixOffset != 0)
                        suffix = readNullTerminatedUnicode(data, position + unicodeSuffixOffset);
                }
                if (suffix == null)
                    suffix = readNullTerminatedAscii(data, position + commonPathSuffixOffset);

                return joinShortcutPath(basePath, suffix);
            }
            if ((linkInfoFlags & 0x2) != 0) {
                int networkOffset = readUInt32(data, position + 20);
                int networkStart = position + networkOffset;
                int networkNameOffset = readUInt32(data, networkStart + 4);
                int networkNameOffsetUnicode = 0;
                if (networkStart + 28 <= linkInfoEnd)
                    networkNameOffsetUnicode = readUInt32(data, networkStart + 24);

                String networkName = null;
                if (networkNameOffsetUnicode != 0)
                    networkName = readNullTerminatedUnicode(data, networkStart + networkNameOffsetUnicode);
                if (networkName == null)
                    networkName = readNullTerminatedAscii(data, networkStart + networkNameOffset);

                int commonPathSuffixOffset = readUInt32(data, position + 24);
                String suffix = readNullTerminatedAscii(data, position + commonPathSuffixOffset);
                return joinShortcutPath(networkName, suffix);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static int readUInt16(byte[] data, int offset) {
        if (offset < 0 || offset + 2 > data.length)
            return 0;
        return (data[offset] & 0xff) | ((data[offset + 1] & 0xff) << 8);
    }

    private static int readUInt32(byte[] data, int offset) {
        if (offset < 0 || offset + 4 > data.length)
            return 0;
        return (data[offset] & 0xff)
                | ((data[offset + 1] & 0xff) << 8)
                | ((data[offset + 2] & 0xff) << 16)
                | ((data[offset + 3] & 0xff) << 24);
    }

    private static String readNullTerminatedAscii(byte[] data, int offset) {
        if (offset < 0 || offset >= data.length)
            return null;
        int end = offset;
        while (end < data.length && data[end] != 0)
            end++;
        if (end == offset)
            return null;
        return new String(data, offset, end - offset, StandardCharsets.US_ASCII);
    }

    private static String readNullTerminatedUnicode(byte[] data, int offset) {
        if (offset < 0 || offset + 2 > data.length)
            return null;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (int i = offset; i + 1 < data.length; i += 2) {
            if (data[i] == 0 && data[i + 1] == 0)
                break;
            bytes.write(data[i]);
            bytes.write(data[i + 1]);
        }
        if (bytes.size() == 0)
            return null;
        return new String(bytes.toByteArray(), StandardCharsets.UTF_16LE);
    }

    private static String joinShortcutPath(String basePath, String suffix) {
        if (basePath == null)
            return null;
        basePath = basePath.trim();
        if (basePath.isEmpty())
            return null;
        if (suffix == null)
            return basePath;
        suffix = suffix.trim();
        if (suffix.isEmpty())
            return basePath;
        if (basePath.endsWith("\\") || suffix.startsWith("\\"))
            return basePath + (suffix.startsWith("\\") ? suffix.substring(1) : suffix);
        return basePath + "\\" + suffix;
    }

    private static String readEnvironmentVariableDataBlock(byte[] data) {
        for (int i = 0; i + 8 <= data.length; i++) {
            if (readUInt32(data, i) != 0xA0000001)
                continue;

            int unicodeOffset = i + 264;
            String unicodeTarget = readNullTerminatedUnicode(data, unicodeOffset);
            if (unicodeTarget != null)
                return unicodeTarget;

            int ansiOffset = i + 4;
            String ansiTarget = readNullTerminatedAscii(data, ansiOffset);
            if (ansiTarget != null)
                return ansiTarget;
        }
        return null;
    }

    private static String expandWindowsEnvironmentVariables(String target) {
        if (target == null)
            return null;
        Pattern pattern = Pattern.compile("%([^%]+)%");
        Matcher matcher = pattern.matcher(target);
        StringBuffer output = new StringBuffer();
        while (matcher.find()) {
            String value = getWindowsEnvironmentValue(matcher.group(1));
            if (value == null)
                return null;
            matcher.appendReplacement(output, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(output);
        return output.toString();
    }

    private static String getWindowsEnvironmentValue(String name) {
        String direct = System.getenv(name);
        if (direct != null)
            return direct;
        for (Map.Entry<String, String> entry : System.getenv().entrySet()) {
            if (entry.getKey().equalsIgnoreCase(name))
                return entry.getValue();
        }
        if ("WINDIR".equalsIgnoreCase(name) || "SYSTEMROOT".equalsIgnoreCase(name))
            return System.getenv("SystemRoot");
        return null;
    }
}
