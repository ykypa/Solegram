/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger.plugins;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Structured plugins in the «Elyx» format: a plain ZIP (.elyx / .eaf / .elyx.zip / .eaf.zip, or any name — it is
 * recognised by its content) with a refmap.{yml,yaml,json} at the root that points at the metainfo, the entry module,
 * the assets, the strings and bundled wheels.
 * <p>
 * Everything about the archive is decided here, in Java, before a byte of it is shown, analyzed or unpacked, and again
 * while it is unpacked: the archive comes from a chat or a download, so it is read as hostile input.
 * <ul>
 * <li>The central directory is parsed by this class, not by java.util.zip.ZipFile: ZipFile tells neither the
 * general-purpose flags (encryption) nor the external attributes (symlinks, devices), and wheels inside the archive
 * need exactly the same checks from memory. Data is inflated with {@link Inflater} and counted as it comes out
 * (declared sizes only have to agree with the real ones, they are never trusted), and each entry's CRC is checked.</li>
 * <li>Names: no absolute paths, drive letters, backslashes, control characters, "." / ".." / empty segments,
 * invalid UTF-8, duplicates (case-insensitive too) or a file that is also a directory.</li>
 * <li>No executable native or opaque code: .so, .pyc, .pyo, .pyd, .jar, .apk, .odex/.vdex/.oat anywhere, ELF files by
 * their magic; .dex only inside the assets dir (flagged in the report: it asks the dex permission). Wheels must be
 * pure Python.</li>
 * <li>Metadata is read by small safe parsers (org.json, a strict YAML subset). metainfo.py — which other runtimes
 * execute — is not supported at all.</li>
 * </ul>
 * Pure Java on purpose (no Android classes): checked on a desktop JVM by solegram/tools/elyx_tests.
 */
public final class ElyxArchive {

    public static final int MAX_ENTRIES = 4096;
    public static final long MAX_TOTAL = 96L * 1024 * 1024;
    public static final long MAX_ENTRY = 32L * 1024 * 1024;
    /** The archive file itself (it can't be bigger than what it unpacks to by much). */
    public static final long MAX_FILE = 96L * 1024 * 1024;
    /** Python source analyzed per file and in all (archive + wheels): the scan's time and memory stay bounded. */
    public static final int MAX_PY_FILE = 1536 * 1024;
    public static final long MAX_PY_TOTAL = 6L * 1024 * 1024;
    private static final int MAX_NAME = 512;
    private static final int MAX_SEGMENT = 255;
    private static final int MAX_DEPTH = 32;
    private static final int MAX_CENTRAL_DIRECTORY = 4 * 1024 * 1024;
    private static final int MAX_META_FILE = 256 * 1024;
    private static final int MAX_WHEELS = 32;

    /** Written by Java next to the unpacked files; the Python runtime trusts only its structure. */
    public static final String META_FILE = ".sg_meta.json";
    /** Where bundled wheels are unpacked, inside the extraction root. */
    public static final String WHEELS_DIR = ".sg_wheels";
    /** Under the plugins dir: <id>/<sha256[:16]>/ per installed archive. Write-protected for plugins (solegram_guard). */
    public static final String EXTRACT_DIR = ".elyx";
    /** The one extension an installed archive gets in the plugins dir. */
    public static final String INSTALLED_EXT = ".elyx";

    private static final String[] REFMAP_NAMES = {"refmap.yaml", "refmap.yml", "refmap.json"};
    private static final String[] METAINFO_NAMES = {"metainfo.yaml", "metainfo.yml", "metainfo.json"};
    public static final Pattern ID = Pattern.compile("^[A-Za-z0-9_]{2,32}$");
    private static final Pattern REQUIREMENT = Pattern.compile("^[A-Za-z0-9_.\\-\\[\\],<>=!~ ;:'\"*+]{1,128}$");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z0-9_]+)\\}");

    /** Executable native / opaque code: refused anywhere in the archive and in wheels. */
    private static final String[] NATIVE_EXT = {".so", ".pyc", ".pyo", ".pyd", ".jar", ".apk", ".odex", ".vdex", ".oat",
        ".dll", ".dylib", ".exe", ".aar"};
    /** A PEP 263 coding declaration (first two lines). */

    private ElyxArchive() {
    }

    // region Errors

    public static final int ERROR_INVALID = 1;
    public static final int ERROR_ENCRYPTED = 2;
    public static final int ERROR_NATIVE = 3;
    public static final int ERROR_METAINFO_PY = 4;
    public static final int ERROR_TOO_BIG = 5;
    public static final int ERROR_NOT_ELYX = 6;
    public static final int ERROR_CHANGED = 7;
    /** A .py that is not strict UTF-8, or declares another encoding (Python would read other text than analyzed). */
    public static final int ERROR_SOURCE = 8;
    /** Compiled Python (.pyc / .pyo) without its source. */
    public static final int ERROR_PYC = 9;
    /** Entry names in a legacy code page without a Unicode path field. */
    public static final int ERROR_NAME_ENCODING = 10;

    /** {@link #code} says what kind of problem (the UI words it), {@link #detail} is the technical part. */
    public static final class ElyxException extends Exception {
        public final int code;
        public final String detail;

        ElyxException(int code, String detail) {
            super(detail);
            this.code = code;
            this.detail = detail;
        }
    }

    private static ElyxException invalid(String detail) {
        return new ElyxException(ERROR_INVALID, detail);
    }
    // endregion

    // region Byte sources (the archive on disk, a wheel in memory)

    interface Source {
        long length() throws IOException;

        void read(long pos, byte[] b, int off, int len) throws IOException;
    }

    static final class FileSource implements Source, AutoCloseable {
        final RandomAccessFile raf;

        FileSource(File f) throws IOException {
            raf = new RandomAccessFile(f, "r");
        }

        @Override
        public long length() throws IOException {
            return raf.length();
        }

        @Override
        public void read(long pos, byte[] b, int off, int len) throws IOException {
            raf.seek(pos);
            raf.readFully(b, off, len);
        }

        @Override
        public void close() throws IOException {
            raf.close();
        }
    }

    static final class BytesSource implements Source {
        final byte[] data;

        BytesSource(byte[] data) {
            this.data = data;
        }

        @Override
        public long length() {
            return data.length;
        }

        @Override
        public void read(long pos, byte[] b, int off, int len) throws IOException {
            if (pos < 0 || pos + len > data.length) {
                throw new IOException("read past the end");
            }
            System.arraycopy(data, (int) pos, b, off, len);
        }
    }

    private static int u16(byte[] b, int p) {
        return (b[p] & 0xFF) | (b[p + 1] & 0xFF) << 8;
    }

    private static long u32(byte[] b, int p) {
        return (u16(b, p) | (long) u16(b, p + 2) << 16) & 0xFFFFFFFFL;
    }
    // endregion

    // region Central directory

    static final class Entry {
        String name;        // without the trailing "/" of a directory
        byte[] rawName;
        boolean dir;
        int flags;
        int method;
        long crc;
        long compressed;
        long size;
        long localOffset;
    }

    static final class Directory {
        final ArrayList<Entry> entries = new ArrayList<>();
        final HashMap<String, Entry> byName = new HashMap<>();
        long cdOffset;

        Entry file(String name) {
            final Entry e = byName.get(name);
            return e != null && !e.dir ? e : null;
        }

        /** Whether some entry lives under {@code dir} (or is that directory). */
        boolean hasDir(String dir) {
            final String prefix = dir + "/";
            for (Entry e : entries) {
                if (e.name.equals(dir) && e.dir || e.name.startsWith(prefix)) {
                    return true;
                }
            }
            return false;
        }
    }

    static Directory readDirectory(Source src) throws IOException, ElyxException {
        final long length = src.length();
        if (length < 22) {
            throw invalid("not a zip archive");
        }
        final int tail = (int) Math.min(length, 22 + 65535);
        final byte[] buf = new byte[tail];
        src.read(length - tail, buf, 0, tail);
        int eocd = -1;
        for (int i = tail - 22; i >= 0; i--) {
            // the end record whose comment reaches exactly the end of the file (no data after the archive)
            if (buf[i] == 'P' && buf[i + 1] == 'K' && buf[i + 2] == 5 && buf[i + 3] == 6 && u16(buf, i + 20) == tail - i - 22) {
                eocd = i;
                break;
            }
        }
        if (eocd < 0) {
            throw invalid("no zip end record");
        }
        final long eocdPos = length - tail + eocd;
        if (eocd >= 20 && buf[eocd - 20] == 'P' && buf[eocd - 19] == 'K' && buf[eocd - 18] == 6 && buf[eocd - 17] == 7) {
            throw invalid("zip64 archives are not supported");
        }
        final int disk = u16(buf, eocd + 4);
        final int cdDisk = u16(buf, eocd + 6);
        final int onDisk = u16(buf, eocd + 8);
        final int count = u16(buf, eocd + 10);
        final long cdSize = u32(buf, eocd + 12);
        final long cdOffset = u32(buf, eocd + 16);
        if (disk != 0 || cdDisk != 0 || onDisk != count) {
            throw invalid("multi-part archives are not supported");
        }
        if (count == 0xFFFF || cdSize == 0xFFFFFFFFL || cdOffset == 0xFFFFFFFFL) {
            throw invalid("zip64 archives are not supported");
        }
        if (count > MAX_ENTRIES) {
            throw new ElyxException(ERROR_TOO_BIG, "more than " + MAX_ENTRIES + " entries");
        }
        if (cdOffset + cdSize > eocdPos || cdSize > MAX_CENTRAL_DIRECTORY) {
            throw invalid("bad central directory");
        }
        final byte[] cd = new byte[(int) cdSize];
        src.read(cdOffset, cd, 0, cd.length);

        final Directory dir = new Directory();
        dir.cdOffset = cdOffset;
        final HashSet<String> folded = new HashSet<>();
        final HashSet<String> files = new HashSet<>();
        int p = 0;
        for (int n = 0; n < count; n++) {
            if (p + 46 > cd.length || u32(cd, p) != 0x02014b50L) {
                throw invalid("bad central directory entry");
            }
            final int madeBy = u16(cd, p + 4);
            final Entry e = new Entry();
            e.flags = u16(cd, p + 8);
            e.method = u16(cd, p + 10);
            e.crc = u32(cd, p + 16);
            e.compressed = u32(cd, p + 20);
            e.size = u32(cd, p + 24);
            final int nameLen = u16(cd, p + 28);
            final int extraLen = u16(cd, p + 30);
            final int commentLen = u16(cd, p + 32);
            final int startDisk = u16(cd, p + 34);
            final long external = u32(cd, p + 38);
            e.localOffset = u32(cd, p + 42);
            if (p + 46 + nameLen + extraLen + commentLen > cd.length) {
                throw invalid("bad central directory entry");
            }
            e.rawName = new byte[nameLen];
            System.arraycopy(cd, p + 46, e.rawName, 0, nameLen);
            final int extraStart = p + 46 + nameLen;
            p += 46 + nameLen + extraLen + commentLen;
            if (macJunk(e.rawName)) {
                // __MACOSX/ and ._* AppleDouble files of the macOS archiver: not part of the plugin, never read
                continue;
            }

            // bit 0: encrypted, bit 6: strong encryption; method 99 is WinZip AES
            if ((e.flags & 0x41) != 0 || e.method == 99) {
                throw new ElyxException(ERROR_ENCRYPTED, "encrypted archives are not supported");
            }
            if (e.method != 0 && e.method != 8) {
                throw invalid("unsupported compression method " + e.method);
            }
            if (startDisk != 0 || e.compressed == 0xFFFFFFFFL || e.size == 0xFFFFFFFFL || e.localOffset == 0xFFFFFFFFL) {
                throw invalid("zip64 archives are not supported");
            }
            final String raw = decodeName(e.rawName, cd, extraStart, extraLen);
            final int host = madeBy >> 8;
            if (host == 3 || host == 19) {
                // Unix / OS X: the upper half of the external attributes is st_mode
                final int type = (int) (external >>> 16) & 0170000;
                if (type == 0120000) {
                    throw invalid("symbolic link in the archive: " + raw);
                }
                if (type != 0 && type != 0100000 && type != 040000) {
                    throw invalid("special file in the archive: " + raw);
                }
            }
            e.dir = raw.endsWith("/");
            e.name = checkName(e.dir ? raw.substring(0, raw.length() - 1) : raw, raw);
            if (e.dir && e.size != 0) {
                throw invalid("directory entry with data: " + raw);
            }
            if (!folded.add(e.name.toLowerCase(Locale.ROOT))) {
                // also "A.py" next to "a.py": one would overwrite the other on a case-insensitive disk, and the
                // importer must never see two candidates for one name
                throw invalid("duplicate entry: " + raw);
            }
            if (!e.dir) {
                files.add(e.name);
            }
            dir.entries.add(e);
            dir.byName.put(e.name, e);
        }
        // a file that is also a directory ("a" and "a/b"): unpacking would fail half-way or replace one by the other
        for (Entry e : dir.entries) {
            int slash = e.name.indexOf('/');
            while (slash > 0) {
                if (files.contains(e.name.substring(0, slash))) {
                    throw invalid("a file is used as a directory: " + e.name);
                }
                slash = e.name.indexOf('/', slash + 1);
            }
        }
        return dir;
    }

    private static boolean macJunk(byte[] raw) {
        final String ascii = new String(raw, StandardCharsets.ISO_8859_1);
        final String base = ascii.substring(ascii.lastIndexOf('/', ascii.length() - 2) + 1);
        return ascii.startsWith("__MACOSX/") || base.startsWith("._");
    }

    private static String strictUtf8(byte[] raw, int off, int len) throws CharacterCodingException {
        return StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(raw, off, len)).toString();
    }

    /**
     * Strictly UTF-8 whatever bit 11 says (legacy code pages would decode differently elsewhere); a name in another
     * encoding is taken only from the Info-ZIP Unicode Path field (0x7075), and only when that field's CRC matches the
     * name it stands for.
     */
    private static String decodeName(byte[] raw, byte[] cd, int extraStart, int extraLen) throws ElyxException {
        try {
            return strictUtf8(raw, 0, raw.length);
        } catch (CharacterCodingException ignore) {
        }
        int q = extraStart;
        final int end = extraStart + extraLen;
        while (q + 4 <= end) {
            final int id = u16(cd, q);
            final int size = u16(cd, q + 2);
            if (q + 4 + size > end) {
                break;
            }
            if (id == 0x7075 && size >= 5 && cd[q + 4] == 1) {
                final CRC32 crc = new CRC32();
                crc.update(raw, 0, raw.length);
                if (crc.getValue() == u32(cd, q + 5)) {
                    try {
                        return strictUtf8(cd, q + 9, size - 5);
                    } catch (CharacterCodingException ignore) {
                    }
                }
            }
            q += 4 + size;
        }
        throw new ElyxException(ERROR_NAME_ENCODING, "the archive uses an unsupported name encoding");
    }

    /** The normalized relative path (segments joined by "/"), or an error for anything unsafe. */
    static String checkName(String name, String shown) throws ElyxException {
        if (name.isEmpty() || name.length() > MAX_NAME) {
            throw invalid("bad entry name: " + shown);
        }
        for (int i = 0; i < name.length(); i++) {
            final char c = name.charAt(i);
            // backslashes and colons: Windows separators / drive letters; controls and NUL: names that print differently
            if (c < 0x20 || c == 0x7F || c == '\\' || c == ':' || c == ' ' || c == ' ' || c == '﻿') {
                throw invalid("unsafe entry name: " + printable(shown));
            }
        }
        if (name.startsWith("/")) {
            throw invalid("absolute path in the archive: " + shown);
        }
        final String[] parts = name.split("/", -1);
        if (parts.length > MAX_DEPTH) {
            throw invalid("path too deep: " + shown);
        }
        for (String part : parts) {
            if (part.isEmpty() || part.equals(".") || part.equals("..") || part.getBytes(StandardCharsets.UTF_8).length > MAX_SEGMENT) {
                throw invalid("unsafe path in the archive: " + shown);
            }
        }
        if (parts[0].equals(META_FILE) || parts[0].equals(WHEELS_DIR)) {
            // the names Solegram writes into the extraction root itself
            throw invalid("reserved name in the archive: " + shown);
        }
        return name;
    }

    private static String printable(String s) {
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length() && sb.length() < 120; i++) {
            final char c = s.charAt(i);
            sb.append(c < 0x20 || c == 0x7F ? '?' : c);
        }
        return sb.toString();
    }
    // endregion

    // region Inflating

    /** Shared countdown of unpacked bytes: what really came out of the inflater, whatever the headers claim. */
    static final class Budget {
        long left;

        Budget(long total) {
            left = total;
        }
    }

    static byte[] readEntry(Source src, Directory dir, Entry e, Budget budget) throws IOException, ElyxException {
        if (e.size > MAX_ENTRY || e.size > budget.left) {
            throw new ElyxException(ERROR_TOO_BIG, "entry too big: " + e.name);
        }
        final byte[] local = new byte[30];
        src.read(e.localOffset, local, 0, 30);
        if (u32(local, 0) != 0x04034b50L) {
            throw invalid("bad local header: " + e.name);
        }
        final int localFlags = u16(local, 6);
        final int localMethod = u16(local, 8);
        final int nameLen = u16(local, 26);
        final int extraLen = u16(local, 28);
        if ((localFlags & 0x41) != 0) {
            throw new ElyxException(ERROR_ENCRYPTED, "encrypted archives are not supported");
        }
        if (localMethod != e.method || nameLen != e.rawName.length) {
            throw invalid("local header does not match the directory: " + e.name);
        }
        final byte[] localName = new byte[nameLen];
        src.read(e.localOffset + 30, localName, 0, nameLen);
        if (!java.util.Arrays.equals(localName, e.rawName)) {
            throw invalid("local header does not match the directory: " + e.name);
        }
        final long start = e.localOffset + 30 + nameLen + extraLen;
        if (start + e.compressed > dir.cdOffset) {
            throw invalid("entry data overlaps the directory: " + e.name);
        }
        final long cap = Math.min(MAX_ENTRY, budget.left);
        final ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(e.size, 1 << 20) + 16);
        final byte[] in = new byte[64 * 1024];
        long done = 0;
        if (e.method == 0) {
            if (e.compressed != e.size) {
                throw invalid("stored entry sizes differ: " + e.name);
            }
            while (done < e.compressed) {
                final int n = (int) Math.min(in.length, e.compressed - done);
                src.read(start + done, in, 0, n);
                out.write(in, 0, n);
                done += n;
            }
        } else {
            final Inflater inflater = new Inflater(true);
            final byte[] chunk = new byte[64 * 1024];
            long read = 0;
            boolean dummy = false;
            try {
                while (!inflater.finished()) {
                    if (inflater.needsInput()) {
                        if (read < e.compressed) {
                            final int n = (int) Math.min(in.length, e.compressed - read);
                            src.read(start + read, in, 0, n);
                            read += n;
                            inflater.setInput(in, 0, n);
                        } else if (!dummy) {
                            // raw deflate may want one extra byte to see the end of the stream
                            dummy = true;
                            inflater.setInput(new byte[1], 0, 1);
                        } else {
                            throw invalid("truncated entry: " + e.name);
                        }
                    }
                    if (inflater.needsDictionary()) {
                        throw invalid("bad deflate stream: " + e.name);
                    }
                    final int n = inflater.inflate(chunk);
                    done += n;
                    if (done > cap) {
                        throw new ElyxException(ERROR_TOO_BIG, "entry unpacks to too much: " + e.name);
                    }
                    out.write(chunk, 0, n);
                }
            } catch (DataFormatException ex) {
                throw invalid("bad deflate stream: " + e.name);
            } finally {
                inflater.end();
            }
        }
        if (done != e.size || done > cap) {
            throw invalid("entry size does not match its header: " + e.name);
        }
        final byte[] data = out.toByteArray();
        final CRC32 crc = new CRC32();
        crc.update(data, 0, data.length);
        if (crc.getValue() != e.crc) {
            throw invalid("CRC mismatch: " + e.name);
        }
        budget.left -= data.length;
        return data;
    }
    // endregion

    // region Safe metadata parsers

    /**
     * A strict subset of YAML, enough for refmap / metainfo / strings files as people (and yaml.dump) write them:
     * top-level {@code key: value} with plain, 'single' or "double" quoted scalars — also continued on more-indented
     * lines (folded as YAML does), double-quote escapes (backslash x, u and U hex codes; a trailing backslash joining lines),
     * | and > block scalars (with -/+ chomping and an indentation digit), {@code key:} with the value on the next
     * indented line(s), lists ({@code - item} lines or {@code [a, b]}) and one level of nested maps (requires:,
     * mandochka:). Comments, CRLF and a BOM are fine; tabs are not taken as indentation (YAML forbids it). Anchors, tags,
     * flow maps, documents and anything deeper are ignored. Never executes or constructs anything: values are Strings,
     * List&lt;String&gt; or Map&lt;String,String&gt;.
     */
    public static LinkedHashMap<String, Object> parseYaml(String text) {
        final LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        if (text.startsWith("﻿")) {
            text = text.substring(1);
        }
        final String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        final int[] pos = {0};
        while (pos[0] < lines.length) {
            final String line = lines[pos[0]];
            if (blank(line) || indent(line) > 0 || badIndent(line) || line.startsWith("---") || line.startsWith("...")) {
                pos[0]++;
                continue;
            }
            final int colon = keyColon(line);
            if (colon <= 0) {
                pos[0]++;
                continue;
            }
            final String key = unquoteKey(line.substring(0, colon).trim());
            final String rest = line.substring(colon + 1);
            pos[0]++;
            final Object value = value(lines, pos, rest, 0);
            if (key != null && value != SKIP) {
                out.put(key, value);
            }
        }
        return out;
    }

    private static final Object SKIP = new Object();

    /** The value after "key:" on a line of indentation {@code parentIndent}; {@code pos} is the next line. */
    private static Object value(String[] lines, int[] pos, String rest, int parentIndent) {
        final String r = rest.trim();
        final String head = stripComment(r).trim();
        if (head.matches("[|>]([1-9])?[+-]?|[|>][+-]?([1-9])?")) {
            return blockScalar(lines, pos, head, parentIndent);
        }
        if (r.startsWith("\"") || r.startsWith("'")) {
            return quoted(lines, pos, r, parentIndent);
        }
        if (head.startsWith("[")) {
            final StringBuilder flow = new StringBuilder(head);
            // only the newly added line is searched for the closing bracket (re-scanning the whole buffer was quadratic)
            boolean closed = head.indexOf(']') >= 0;
            while (!closed && pos[0] < lines.length && moreIndented(lines[pos[0]], parentIndent)) {
                final String more = stripComment(lines[pos[0]++].trim());
                flow.append(' ').append(more);
                closed = more.indexOf(']') >= 0;
            }
            final List<String> list = flowList(flow.toString());
            return list != null ? list : SKIP;
        }
        if (head.startsWith("{") || head.startsWith("&") || head.startsWith("*") || head.startsWith("!")) {
            // flow maps, anchors, aliases, tags: not part of the subset (their continuation lines go with them)
            while (pos[0] < lines.length && moreIndented(lines[pos[0]], parentIndent)) {
                pos[0]++;
            }
            return SKIP;
        }
        if (head.isEmpty()) {
            return block(lines, pos, parentIndent);
        }
        return plain(lines, pos, head, parentIndent);
    }

    /** A plain scalar and its continuation lines (more indented, folded: a line break is a space, a blank line a \n). */
    private static String plain(String[] lines, int[] pos, String first, int parentIndent) {
        final StringBuilder sb = new StringBuilder(first);
        int blanks = 0;
        while (pos[0] < lines.length) {
            final String l = lines[pos[0]];
            if (blank(l) && !l.trim().startsWith("#")) {
                blanks++;
                pos[0]++;
                continue;
            }
            final String t = l.trim();
            if (!moreIndented(l, parentIndent) || t.startsWith("#")) {
                break;
            }
            if (t.startsWith("- ") || keyColon(t) > 0) {
                break; // a list item or a key: not a continuation (the value ended)
            }
            sb.append(blanks > 0 ? repeat('\n', blanks) : " ").append(stripComment(t).trim());
            blanks = 0;
            pos[0]++;
        }
        final String v = sb.toString();
        return v.equals("~") || v.equals("null") || v.equals("Null") || v.equals("NULL") ? null : v;
    }

    /** "double" or 'single' quoted, possibly over several lines. */
    private static Object quoted(String[] lines, int[] pos, String first, int parentIndent) {
        final char q = first.charAt(0);
        final ArrayList<String> segments = new ArrayList<>();
        String cur = first.substring(1);
        while (true) {
            final int close = closingQuote(cur, q);
            if (close >= 0) {
                segments.add(cur.substring(0, close));
                break;
            }
            segments.add(cur);
            if (pos[0] >= lines.length || !(blank(lines[pos[0]]) || moreIndented(lines[pos[0]], parentIndent))) {
                return SKIP; // never closed: not a value we understand
            }
            cur = lines[pos[0]++];
        }
        return q == '"' ? foldDouble(segments) : foldSingle(segments);
    }

    /** Index of the closing quote in s, or -1 (in "...", \" is escaped; in '...', '' is a quote). */
    private static int closingQuote(String s, char q) {
        for (int i = 0; i < s.length(); i++) {
            final char c = s.charAt(i);
            if (q == '"' && c == '\\') {
                i++;
            } else if (c == q) {
                if (q == '\'' && i + 1 < s.length() && s.charAt(i + 1) == '\'') {
                    i++;
                    continue;
                }
                return i;
            }
        }
        return -1;
    }

    private static String foldSingle(ArrayList<String> segments) {
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < segments.size(); i++) {
            String seg = segments.get(i);
            if (i > 0) {
                seg = ltrim(seg);
            }
            if (i < segments.size() - 1) {
                seg = rtrim(seg);
            }
            if (i > 0) {
                if (seg.isEmpty() && i < segments.size() - 1) {
                    sb.append('\n');
                    continue;
                }
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') {
                    sb.append(' ');
                }
            }
            sb.append(seg.replace("''", "'"));
        }
        return sb.toString();
    }

    private static String foldDouble(ArrayList<String> segments) {
        final StringBuilder sb = new StringBuilder();
        boolean joined = false; // the previous line ended with an escaped line break (a trailing backslash)
        boolean pendingBreak = false;
        for (int i = 0; i < segments.size(); i++) {
            String seg = segments.get(i);
            if (i > 0) {
                seg = ltrim(seg);
                if (seg.isEmpty() && i < segments.size() - 1) {
                    sb.append('\n');
                    pendingBreak = false;
                    continue;
                }
                if (pendingBreak) {
                    sb.append(' ');
                }
            }
            boolean last = i == segments.size() - 1;
            if (!last) {
                // a trailing backslash escapes the line break; otherwise trailing blanks go
                int end = seg.length();
                int slashes = 0;
                while (end - slashes - 1 >= 0 && seg.charAt(end - slashes - 1) == '\\') {
                    slashes++;
                }
                if (slashes % 2 == 1) {
                    seg = seg.substring(0, end - 1);
                    joined = true;
                } else {
                    seg = rtrim(seg);
                    joined = false;
                }
            }
            unescape(seg, sb);
            pendingBreak = !last && !joined;
        }
        return sb.toString();
    }

    private static void unescape(String s, StringBuilder sb) {
        for (int i = 0; i < s.length(); i++) {
            final char c = s.charAt(i);
            if (c != '\\' || i + 1 >= s.length()) {
                sb.append(c);
                continue;
            }
            final char e = s.charAt(++i);
            switch (e) {
                case '0': sb.append('\0'); break;
                case 'a': sb.append('\u0007'); break;
                case 'b': sb.append('\b'); break;
                case 't': case '\t': sb.append('\t'); break;
                case 'n': sb.append('\n'); break;
                case 'v': sb.append('\u000B'); break;
                case 'f': sb.append('\f'); break;
                case 'r': sb.append('\r'); break;
                case 'e': sb.append('\u001B'); break;
                case ' ': sb.append(' '); break;
                case 'N': sb.append('\u0085'); break;
                case '_': sb.append(' '); break;
                case 'L': sb.append(' '); break;
                case 'P': sb.append(' '); break;
                case 'x': case 'u': case 'U': {
                    final int n = e == 'x' ? 2 : e == 'u' ? 4 : 8;
                    if (i + n < s.length()) {
                        try {
                            final int cp = Integer.parseInt(s.substring(i + 1, i + 1 + n), 16);
                            if (Character.isValidCodePoint(cp)) {
                                sb.appendCodePoint(cp);
                                i += n;
                                break;
                            }
                        } catch (RuntimeException ignore) {
                        }
                    }
                    sb.append(e);
                    break;
                }
                default: sb.append(e); // \" \\ \/ and anything else: the character itself
            }
        }
    }

    /** | and > block scalars (indentation digit, -/+ chomping). */
    private static String blockScalar(String[] lines, int[] pos, String head, int parentIndent) {
        final boolean folded = head.charAt(0) == '>';
        final char chomp = head.indexOf('-') >= 0 ? '-' : head.indexOf('+') >= 0 ? '+' : ' ';
        int blockIndent = -1;
        for (int k = 1; k < head.length(); k++) {
            if (Character.isDigit(head.charAt(k))) {
                blockIndent = parentIndent + (head.charAt(k) - '0');
            }
        }
        final ArrayList<String> body = new ArrayList<>();
        while (pos[0] < lines.length) {
            final String l = lines[pos[0]];
            if (l.trim().isEmpty()) {
                body.add("");
                pos[0]++;
                continue;
            }
            final int ind = indent(l);
            if (blockIndent < 0) {
                if (ind <= parentIndent) {
                    break;
                }
                blockIndent = ind;
            }
            if (ind < blockIndent) {
                break;
            }
            body.add(l.substring(blockIndent));
            pos[0]++;
        }
        int trailing = 0;
        while (!body.isEmpty() && body.get(body.size() - 1).isEmpty()) {
            body.remove(body.size() - 1);
            trailing++;
        }
        final StringBuilder sb = new StringBuilder();
        for (int k = 0; k < body.size(); k++) {
            final String l = body.get(k);
            if (k > 0) {
                final String prev = body.get(k - 1);
                final boolean joinWithSpace = folded && !prev.isEmpty() && !l.isEmpty()
                    && !prev.startsWith(" ") && !l.startsWith(" ") && !prev.startsWith("\t") && !l.startsWith("\t");
                if (joinWithSpace) {
                    sb.append(' ');
                } else if (folded && l.isEmpty() && k + 1 < body.size() && !prev.isEmpty()) {
                    // in a folded block, the break before a blank line is folded away; the blank line itself stays
                    continue;
                } else {
                    sb.append('\n');
                }
            }
            sb.append(l);
        }
        if (body.isEmpty()) {
            return chomp == '+' ? repeat('\n', trailing) : "";
        }
        if (chomp == '-') {
            return sb.toString();
        }
        return chomp == '+' ? sb.append(repeat('\n', trailing + 1)).toString() : sb.append('\n').toString();
    }

    /** {@code key:} followed by indented lines: a list, a one-level map, or a plain scalar on the next lines. */
    private static Object block(String[] lines, int[] pos, int parentIndent) {
        int first = pos[0];
        while (first < lines.length && blank(lines[first])) {
            first++;
        }
        if (first >= lines.length || !moreIndented(lines[first], parentIndent) && !lines[first].startsWith("- ")) {
            return null;
        }
        final String t = lines[first].trim();
        if (t.startsWith("- ") || t.equals("-")) {
            final int itemIndent = indent(lines[first]);
            final ArrayList<String> list = new ArrayList<>();
            pos[0] = first;
            while (pos[0] < lines.length) {
                final String l = lines[pos[0]];
                if (blank(l)) {
                    pos[0]++;
                    continue;
                }
                final String lt = l.trim();
                if (indent(l) != itemIndent || !(lt.startsWith("- ") || lt.equals("-"))) {
                    break;
                }
                pos[0]++;
                final Object v = value(lines, pos, lt.substring(1), itemIndent);
                if (v instanceof String) {
                    list.add((String) v);
                }
            }
            return list;
        }
        if (keyColon(t) > 0) {
            final int mapIndent = indent(lines[first]);
            final LinkedHashMap<String, String> map = new LinkedHashMap<>();
            pos[0] = first;
            while (pos[0] < lines.length) {
                final String l = lines[pos[0]];
                if (blank(l)) {
                    pos[0]++;
                    continue;
                }
                if (indent(l) != mapIndent) {
                    break;
                }
                final String lt = l.trim();
                final int c = keyColon(lt);
                pos[0]++;
                if (c <= 0) {
                    continue;
                }
                final String k = unquoteKey(lt.substring(0, c).trim());
                final Object v = value(lines, pos, lt.substring(c + 1), mapIndent);
                if (k != null) {
                    map.put(k, v instanceof String ? (String) v : "");
                }
            }
            return map;
        }
        pos[0] = first + 1;
        return plain(lines, pos, stripComment(t).trim(), parentIndent);
    }

    private static boolean blank(String line) {
        final String t = line.trim();
        return t.isEmpty() || t.startsWith("#");
    }

    /** Spaces only: YAML never takes tabs for indentation. */
    private static int indent(String line) {
        int n = 0;
        while (n < line.length() && line.charAt(n) == ' ') {
            n++;
        }
        return n;
    }

    /** A line indented with a tab: not YAML, ignored. */
    private static boolean badIndent(String line) {
        final int n = indent(line);
        return n < line.length() && line.charAt(n) == '\t' && !line.trim().isEmpty();
    }

    private static boolean moreIndented(String line, int parentIndent) {
        return !badIndent(line) && indent(line) > parentIndent && !line.trim().isEmpty();
    }

    private static String repeat(char c, int n) {
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append(c);
        }
        return sb.toString();
    }

    private static String ltrim(String s) {
        int i = 0;
        while (i < s.length() && (s.charAt(i) == ' ' || s.charAt(i) == '\t')) {
            i++;
        }
        return s.substring(i);
    }

    private static String rtrim(String s) {
        int i = s.length();
        while (i > 0 && (s.charAt(i - 1) == ' ' || s.charAt(i - 1) == '\t')) {
            i--;
        }
        return s.substring(0, i);
    }

    /** The colon that ends a mapping key (outside quotes, followed by a blank or the line's end), or -1. */
    private static int keyColon(String line) {
        char quote = 0;
        final int start = indent(line);
        for (int i = start; i < line.length(); i++) {
            final char c = line.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if ((c == '"' || c == '\'') && i == start) {
                quote = c;
            } else if (c == '#' && (i == start || line.charAt(i - 1) == ' ')) {
                return -1;
            } else if (c == ':' && (i + 1 == line.length() || line.charAt(i + 1) == ' ' || line.charAt(i + 1) == '\t')) {
                return i;
            }
        }
        return -1;
    }

    private static String unquoteKey(String key) {
        final String k = scalar(key);
        return k == null || k.isEmpty() || k.length() > 64 ? null : k;
    }

    /** Drops a " # comment" that is not inside quotes. */
    private static String stripComment(String s) {
        char quote = 0;
        for (int i = 0; i < s.length(); i++) {
            final char c = s.charAt(i);
            if (quote != 0) {
                if (c == '\\' && quote == '"') {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
            } else if ((c == '"' || c == '\'') && (i == 0 || s.charAt(i - 1) == ' ' || s.charAt(i - 1) == '[' || s.charAt(i - 1) == ',')) {
                quote = c;
            } else if (c == '#' && (i == 0 || s.charAt(i - 1) == ' ' || s.charAt(i - 1) == '\t')) {
                return s.substring(0, i);
            }
        }
        return s;
    }

    /** One single-line scalar: "double" (with escapes), 'single', or plain text; null for "~" / "null". */
    static String scalar(String s) {
        s = s.trim();
        if (s.isEmpty() || s.equals("~") || s.equals("null") || s.equals("Null") || s.equals("NULL")) {
            return s.isEmpty() ? "" : null;
        }
        if (s.length() >= 2 && s.charAt(0) == '\'' && s.charAt(s.length() - 1) == '\'') {
            return s.substring(1, s.length() - 1).replace("''", "'");
        }
        if (s.length() >= 2 && s.charAt(0) == '"' && s.charAt(s.length() - 1) == '"') {
            final StringBuilder sb = new StringBuilder();
            unescape(s.substring(1, s.length() - 1), sb);
            return sb.toString();
        }
        return s;
    }

    private static List<String> flowList(String s) {
        final int end = s.lastIndexOf(']');
        if (end < 0) {
            return null;
        }
        final ArrayList<String> list = new ArrayList<>();
        final String body = s.substring(1, end);
        final StringBuilder cur = new StringBuilder();
        char quote = 0;
        for (int i = 0; i < body.length(); i++) {
            final char c = body.charAt(i);
            if (quote != 0) {
                if (c == '\\' && quote == '"' && i + 1 < body.length()) {
                    cur.append(c).append(body.charAt(++i));
                    continue;
                }
                if (c == quote) {
                    quote = 0;
                }
                cur.append(c);
            } else if (c == '"' || c == '\'') {
                quote = c;
                cur.append(c);
            } else if (c == ',') {
                final String v = scalar(cur.toString());
                if (v != null && !v.isEmpty()) {
                    list.add(v);
                }
                cur.setLength(0);
            } else if (c == '[' || c == '{') {
                return null; // nested flow collections: outside the subset
            } else {
                cur.append(c);
            }
        }
        final String v = scalar(cur.toString());
        if (v != null && !v.isEmpty()) {
            list.add(v);
        }
        return list;
    }

    /** JSON through org.json: top-level scalars, lists of scalars and one level of nested maps, as the YAML subset. */
    static LinkedHashMap<String, Object> parseJson(String text) throws ElyxException {
        final LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        try {
            final JSONObject o = new JSONObject(text.startsWith("﻿") ? text.substring(1) : text);
            final Iterator<String> keys = o.keys();
            while (keys.hasNext()) {
                final String k = keys.next();
                if (k.isEmpty() || k.length() > 64) {
                    continue;
                }
                final Object v = o.opt(k);
                if (v instanceof JSONArray) {
                    final JSONArray a = (JSONArray) v;
                    final ArrayList<String> list = new ArrayList<>();
                    for (int i = 0; i < a.length() && i < 256; i++) {
                        final Object x = a.opt(i);
                        if (x instanceof String || x instanceof Number || x instanceof Boolean) {
                            list.add(String.valueOf(x));
                        }
                    }
                    out.put(k, list);
                } else if (v instanceof JSONObject) {
                    final JSONObject m = (JSONObject) v;
                    final LinkedHashMap<String, String> map = new LinkedHashMap<>();
                    final Iterator<String> mk = m.keys();
                    while (mk.hasNext() && map.size() < 256) {
                        final String kk = mk.next();
                        final Object x = m.opt(kk);
                        map.put(kk, x == null || x == JSONObject.NULL ? "" : String.valueOf(x));
                    }
                    out.put(k, map);
                } else if (v == null || v == JSONObject.NULL) {
                    out.put(k, null);
                } else {
                    out.put(k, String.valueOf(v));
                }
            }
        } catch (org.json.JSONException e) {
            throw invalid("bad JSON: " + e.getMessage());
        }
        return out;
    }

    private static LinkedHashMap<String, Object> parseMapping(String name, byte[] data) throws ElyxException {
        if (data.length > MAX_META_FILE) {
            throw invalid(name + " is too big");
        }
        final String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(data)).toString();
        } catch (CharacterCodingException e) {
            throw invalid(name + " is not valid UTF-8");
        }
        return name.toLowerCase(Locale.ROOT).endsWith(".json") ? parseJson(text) : parseYaml(text);
    }
    // endregion

    // region Inspecting

    /** What an archive holds, checked; produced by {@link #inspect} (and by {@link #extract} while unpacking). */
    public static final class Info {
        public String sha256;
        public long size;

        public String id;
        public String name;
        public String description = "";
        public String author = "";
        public String version = "1.0";
        public String icon;
        public String appVersion;
        public String minVersion;
        public String sdkVersion;
        public String category;
        public boolean beta;
        public final ArrayList<String> requirements = new ArrayList<>();

        /** refmap as written (paths normalized), for the plugin's elyx.refmap. */
        public final LinkedHashMap<String, String> refmap = new LinkedHashMap<>();
        /** Relative path of the entry module (a .py file). */
        public String entry;
        public String assetsDir;
        public String stringsPath;
        public String wheelsDir;
        /** The .whl files (relative paths) and the folder name each is unpacked to under .sg_wheels. */
        public final LinkedHashMap<String, String> wheels = new LinkedHashMap<>();
        /** Every Python source: archive paths, and "<wheel>!/<path>" for wheel contents. For the security report. */
        public final LinkedHashMap<String, byte[]> sources = new LinkedHashMap<>();
        /** .dex files inside the assets dir (refused elsewhere). */
        public final ArrayList<String> dexFiles = new ArrayList<>();
        public long unpacked;

        public PluginMeta toMeta(File file) {
            final PluginMeta meta = new PluginMeta();
            meta.id = id;
            meta.name = name;
            meta.description = description;
            meta.author = author;
            meta.version = version;
            meta.icon = icon;
            meta.appVersion = appVersion != null ? appVersion : minVersion != null ? ">=" + minVersion : null;
            meta.sdkVersion = sdkVersion;
            meta.requirements = new ArrayList<>(requirements);
            meta.elyx = true;
            meta.file = file;
            return meta;
        }
    }

    /** Receives what gets unpacked (archive files, then wheel files). */
    interface Sink {
        void file(String path, byte[] data) throws IOException;
    }

    /** Whether the file is an Elyx archive: a zip with a refmap at its root. Reads only the zip directory. */
    public static boolean isElyxArchive(File file) {
        if (file == null || !file.isFile() || file.length() > MAX_FILE || !hasZipMagic(file)) {
            return false;
        }
        try (FileSource src = new FileSource(file)) {
            return refmapName(readDirectory(src)) != null;
        } catch (Throwable e) {
            // an unreadable or unsafe zip: inspect() gives the reason when it is installed as an Elyx archive
            return looksLikeElyxDespiteErrors(file);
        }
    }

    /**
     * A zip whose directory we refuse (encrypted, a symlink...) but that names a refmap at its root is still an Elyx
     * archive: it must get the Elyx error, not be read as a single-file plugin.
     */
    private static boolean looksLikeElyxDespiteErrors(File file) {
        final long len = file.length();
        // only the end of the file, where the directory lives: this runs on the UI thread for a tapped .zip
        final int tail = (int) Math.min(len, 22 + 65535 + 256 * 1024);
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            final byte[] buf = new byte[tail];
            raf.seek(len - tail);
            raf.readFully(buf);
            final String s = new String(buf, StandardCharsets.ISO_8859_1);
            for (String name : REFMAP_NAMES) {
                if (s.contains(name)) {
                    return true;
                }
            }
        } catch (Throwable ignore) {
        }
        return false;
    }

    public static boolean hasZipMagic(File file) {
        try (InputStream in = new FileInputStream(file)) {
            final byte[] m = new byte[4];
            return in.read(m) == 4 && m[0] == 'P' && m[1] == 'K' && m[2] == 3 && m[3] == 4;
        } catch (Throwable e) {
            return false;
        }
    }

    public static boolean isElyxName(String fileName) {
        if (fileName == null) {
            return false;
        }
        final String lower = fileName.toLowerCase(Locale.ROOT).trim();
        return lower.endsWith(".elyx") || lower.endsWith(".eaf") || lower.endsWith(".elyx.zip") || lower.endsWith(".eaf.zip");
    }

    private static String refmapName(Directory dir) {
        for (String name : REFMAP_NAMES) {
            if (dir.file(name) != null) {
                return name;
            }
        }
        return null;
    }

    /** Validates the whole archive (every byte is inflated and counted) and reads its metadata. Background only. */
    public static Info inspect(File file) throws IOException, ElyxException {
        return process(file, null, true);
    }

    /**
     * Metadata only (the plugin list at start, the install sheet's header): the directory and every name are checked
     * as always, but only the refmap, metainfo and strings are inflated. Whatever runs or gets reviewed comes from
     * {@link #inspect} / {@link #extract}, which read everything.
     */
    public static Info readMeta(File file) throws IOException, ElyxException {
        return process(file, null, false);
    }

    private static Info process(File file, Sink sink, boolean full) throws IOException, ElyxException {
        if (file == null || !file.isFile()) {
            throw invalid("no file");
        }
        if (file.length() > MAX_FILE) {
            throw new ElyxException(ERROR_TOO_BIG, "the archive is larger than " + (MAX_FILE >> 20) + " MB");
        }
        if (!hasZipMagic(file)) {
            throw new ElyxException(ERROR_NOT_ELYX, "not a zip archive");
        }
        final Info info = new Info();
        info.size = file.length();
        info.sha256 = full ? sha256(file) : null;
        try (FileSource src = new FileSource(file)) {
            final Directory dir = readDirectory(src);
            final String refmapName = refmapName(dir);
            if (refmapName == null) {
                throw new ElyxException(ERROR_NOT_ELYX, "no refmap.yml / refmap.yaml / refmap.json at the archive root");
            }
            long declared = 0;
            for (Entry e : dir.entries) {
                if (e.size > MAX_ENTRY) {
                    throw new ElyxException(ERROR_TOO_BIG, "entry too big: " + e.name);
                }
                declared += e.size;
            }
            if (declared > MAX_TOTAL) {
                throw new ElyxException(ERROR_TOO_BIG, "the archive unpacks to more than " + (MAX_TOTAL >> 20) + " MB");
            }
            final Budget budget = new Budget(MAX_TOTAL);
            readRefmap(info, dir, parseMapping(refmapName, readEntry(src, dir, dir.file(refmapName), budget)));
            // the refmap itself was counted once; everything (it included) is counted again below, so start over
            final Budget all = new Budget(MAX_TOTAL);
            final Budget wheelBudget = new Budget(MAX_TOTAL);
            final Budget pyBudget = new Budget(MAX_PY_TOTAL);
            // the sources are kept only for the security report (not while unpacking, not for the metadata)
            final boolean keepSources = full && sink == null;
            final HashMap<String, byte[]> kept = new HashMap<>();
            for (Entry e : dir.entries) {
                if (e.dir || skipped(dir, e.name)) {
                    continue;
                }
                checkType(info, dir, e.name);
                final boolean meta = e.name.equals(refmapName) || isMetaCandidate(info, e.name);
                final String wheelFolder = info.wheels.get(e.name);
                if (!full && !meta) {
                    continue;
                }
                final byte[] data = readEntry(src, dir, e, all);
                checkMagic(info, e.name, data, wheelFolder != null);
                if (e.name.toLowerCase(Locale.ROOT).endsWith(".py")) {
                    checkSource(e.name, data, pyBudget);
                    if (keepSources) {
                        info.sources.put(e.name, data);
                    }
                }
                if (meta) {
                    kept.put(e.name, data);
                }
                if (sink != null) {
                    sink.file(e.name, data);
                }
                if (wheelFolder != null && full) {
                    // checked (and unpacked) right away: wheels are not all held in memory at once
                    readWheel(info, e.name, wheelFolder, data, wheelBudget, pyBudget, keepSources, sink);
                }
            }
            info.unpacked = MAX_TOTAL - all.left;
            readMetainfo(info, dir, kept);
        }
        return info;
    }

    /** Never read, unpacked or run: bytecode caches, and a .pyc / .pyo next to its own source. */
    private static boolean skipped(Directory dir, String name) {
        if (name.startsWith("__pycache__/") || name.contains("/__pycache__/")) {
            return true;
        }
        final String lower = name.toLowerCase(Locale.ROOT);
        return (lower.endsWith(".pyc") || lower.endsWith(".pyo")) && dir.file(name.substring(0, name.length() - 1)) != null;
    }

    /**
     * A Python source must be strict UTF-8 with no other coding declared: the importer compiles the decoded text, the
     * analysis reads the same text; anything else could be read differently by one of them. Size-capped for the scan.
     */
    static void checkSource(String name, byte[] data, Budget pyBudget) throws ElyxException {
        if (data.length > MAX_PY_FILE) {
            throw new ElyxException(ERROR_TOO_BIG, "a Python file over " + (MAX_PY_FILE / 1024) + " KB: " + name);
        }
        pyBudget.left -= data.length;
        if (pyBudget.left < 0) {
            throw new ElyxException(ERROR_TOO_BIG, "more than " + (MAX_PY_TOTAL >> 20) + " MB of Python source");
        }
        final String text;
        try {
            text = strictUtf8(data, 0, data.length);
        } catch (CharacterCodingException e) {
            throw new ElyxException(ERROR_SOURCE, name);
        }
        // a declared coding (ascii, latin-1 in old libraries…) doesn't matter: the file must be strict UTF-8 above, and
        // the runtime compiles the decoded TEXT (solegram_guard.source_text), for which Python ignores the cookie
    }

    private static boolean isMetaCandidate(Info info, String name) {
        if (name.startsWith("metainfo.") || name.equals(info.refmap.get("metainfo"))) {
            return true;
        }
        final String strings = info.stringsPath;
        return strings != null && (name.equals(strings) || name.startsWith(strings + "/") && name.indexOf('/', strings.length() + 1) < 0);
    }

    private static String relPath(Object value, String key) throws ElyxException {
        if (!(value instanceof String)) {
            throw invalid("refmap key " + key + " must be a path");
        }
        String v = ((String) value).trim();
        while (v.startsWith("./") || v.startsWith("/")) {
            v = v.substring(v.startsWith("/") ? 1 : 2);
        }
        while (v.endsWith("/")) {
            v = v.substring(0, v.length() - 1);
        }
        return checkName(v, "refmap " + key + ": " + value);
    }

    private static void readRefmap(Info info, Directory dir, LinkedHashMap<String, Object> map) throws ElyxException {
        if (map.isEmpty()) {
            throw invalid("the refmap is empty");
        }
        for (Map.Entry<String, Object> e : map.entrySet()) {
            if (e.getValue() instanceof String && info.refmap.size() < 64) {
                info.refmap.put(e.getKey(), cap((String) e.getValue(), MAX_NAME));
            }
        }
        if (map.get("metainfo") != null) {
            info.refmap.put("metainfo", relPath(map.get("metainfo"), "metainfo"));
        }
        // the entry module: refmap main, else main.py at the root
        String main = map.get("main") != null ? relPath(map.get("main"), "main") : "main.py";
        if (!main.endsWith(".py")) {
            // "main: src/plugin": the module src/plugin.py, else the package src/plugin/
            if (dir.file(main + ".py") != null) {
                main = main + ".py";
            } else if (dir.file(main + "/__init__.py") != null) {
                main = main + "/__init__.py";
            } else {
                throw invalid("entry module not found: " + main);
            }
        }
        for (String part : main.substring(0, main.length() - 3).split("/")) {
            if (!isIdentifier(part)) {
                throw invalid("the entry module path is not importable: " + main);
            }
        }
        if (dir.file(main) == null) {
            throw invalid("entry module not found: " + main);
        }
        info.entry = main;
        info.refmap.put("main", main);
        // assets: refmap assets, else an assets/ folder when there is one
        if (map.get("assets") != null) {
            // a declared folder that is empty (zip tools drop empty folders) or missing: the plugin gets empty assets
            info.assetsDir = relPath(map.get("assets"), "assets");
            info.refmap.put("assets", info.assetsDir);
        } else if (dir.hasDir("assets")) {
            info.assetsDir = "assets";
        }
        final Object strings = map.get("strings") != null ? map.get("strings") : map.get("locales");
        if (strings != null) {
            final String path = relPath(strings, "strings");
            if (dir.hasDir(path) || dir.file(path) != null) {
                info.stringsPath = path;
            }
        }
        if (map.get("wheels") != null) {
            info.wheelsDir = relPath(map.get("wheels"), "wheels");
            final HashSet<String> used = new HashSet<>();
            for (Entry e : dir.entries) {
                // only direct .whl children of the wheels folder
                if (e.dir || !e.name.startsWith(info.wheelsDir + "/") || e.name.indexOf('/', info.wheelsDir.length() + 1) >= 0
                    || !e.name.toLowerCase(Locale.ROOT).endsWith(".whl")) {
                    continue;
                }
                if (info.wheels.size() >= MAX_WHEELS) {
                    throw new ElyxException(ERROR_TOO_BIG, "more than " + MAX_WHEELS + " wheels");
                }
                final String base = e.name.substring(info.wheelsDir.length() + 1);
                String folder = base.substring(0, base.length() - 4).replaceAll("[^A-Za-z0-9_.\\-]", "_");
                if (folder.startsWith(".")) {
                    folder = "_" + folder;
                }
                while (!used.add(folder.toLowerCase(Locale.ROOT))) {
                    folder = folder + "_";
                }
                info.wheels.put(e.name, folder);
            }
        }
    }

    private static boolean isIdentifier(String s) {
        if (s.isEmpty() || !(Character.isLetter(s.charAt(0)) || s.charAt(0) == '_')) {
            return false;
        }
        for (int i = 1; i < s.length(); i++) {
            final char c = s.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == '_')) {
                return false;
            }
        }
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) >= 128) {
                return false;
            }
        }
        return true;
    }

    private static boolean endsWithAny(String lower, String[] exts) {
        for (String x : exts) {
            if (lower.endsWith(x)) {
                return true;
            }
        }
        return false;
    }

    private static boolean inAssets(Info info, String name) {
        return info.assetsDir != null && name.startsWith(info.assetsDir + "/");
    }

    private static void checkType(Info info, Directory dir, String name) throws ElyxException {
        final String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".pyc") || lower.endsWith(".pyo")) {
            throw new ElyxException(ERROR_PYC, name); // one with its source next to it was skipped already
        }
        if (endsWithAny(lower, NATIVE_EXT)) {
            throw new ElyxException(ERROR_NATIVE, name);
        }
        if (lower.endsWith(".dex")) {
            if (!inAssets(info, name)) {
                throw new ElyxException(ERROR_NATIVE, name);
            }
            info.dexFiles.add(name);
        }
    }

    private static boolean zipMagic(byte[] data) {
        return data.length >= 4 && data[0] == 'P' && data[1] == 'K' && (data[2] == 3 && data[3] == 4 || data[2] == 5 && data[3] == 6);
    }

    /**
     * By content, whatever the name: ELF binaries never, DEX only inside assets, and no archive inside the archive
     * except the declared wheels (a nested zip is code nobody analyzed: zipimport would run it).
     */
    private static void checkMagic(Info info, String name, byte[] data, boolean wheel) throws ElyxException {
        if (data.length >= 4 && data[0] == 0x7F && data[1] == 'E' && data[2] == 'L' && data[3] == 'F') {
            throw new ElyxException(ERROR_NATIVE, name);
        }
        if (zipMagic(data) != wheel) {
            throw wheel ? invalid("a wheel that is not a zip: " + name) : new ElyxException(ERROR_NATIVE, name);
        }
        if (data.length >= 4 && data[0] == 'd' && data[1] == 'e' && data[2] == 'x' && data[3] == '\n') {
            if (!inAssets(info, name)) {
                throw new ElyxException(ERROR_NATIVE, name);
            }
            if (!info.dexFiles.contains(name)) {
                info.dexFiles.add(name);
            }
        }
    }

    private static void readMetainfo(Info info, Directory dir, HashMap<String, byte[]> kept) throws ElyxException {
        String metaName = info.refmap.get("metainfo");
        if (metaName != null) {
            if (metaName.toLowerCase(Locale.ROOT).endsWith(".py")) {
                throw new ElyxException(ERROR_METAINFO_PY, metaName);
            }
            if (dir.file(metaName) == null) {
                throw invalid("metainfo not found: " + metaName);
            }
        } else {
            for (String n : METAINFO_NAMES) {
                if (dir.file(n) != null) {
                    metaName = n;
                    break;
                }
            }
            if (metaName == null) {
                if (dir.file("metainfo.py") != null) {
                    throw new ElyxException(ERROR_METAINFO_PY, "metainfo.py");
                }
                throw invalid("no metainfo.yml / metainfo.yaml / metainfo.json");
            }
        }
        final byte[] data = kept.get(metaName);
        if (data == null) {
            throw invalid("metainfo not found: " + metaName);
        }
        final LinkedHashMap<String, Object> raw = parseMapping(metaName, data);
        // __name__ -> name; a plain key wins over its dunder form
        final LinkedHashMap<String, Object> m = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : raw.entrySet()) {
            String k = e.getKey();
            if (k.length() > 4 && k.startsWith("__") && k.endsWith("__")) {
                k = k.substring(2, k.length() - 2);
                if (raw.containsKey(k)) {
                    continue;
                }
            }
            m.put(k, e.getValue());
        }
        final String id = str(m.get("id"));
        if (id == null || !ID.matcher(id).matches()) {
            throw invalid("bad plugin id (2-32 letters, digits or _): " + (id == null ? "missing" : printable(cap(id, 40))));
        }
        info.id = id;
        final String name = str(m.get("name"));
        if (name == null || name.trim().isEmpty() || name.trim().length() > 128) {
            throw invalid("the plugin name is missing or longer than 128 characters");
        }
        info.name = name.trim();
        info.description = cap(orEmpty(str(m.get("description"))), 4096);
        info.author = cap(orEmpty(str(m.get("author"))), 128);
        final String version = str(m.get("version"));
        info.version = version == null || version.trim().isEmpty() ? "1.0" : cap(version.trim(), 64);
        info.icon = capOrNull(str(m.get("icon")), 128);
        info.appVersion = capOrNull(str(m.get("app_version")), 64);
        info.minVersion = capOrNull(str(m.get("min_version")), 64);
        info.sdkVersion = capOrNull(str(m.get("sdk_version")), 64);
        info.category = capOrNull(str(m.get("category")), 64);
        final String beta = str(m.get("beta"));
        info.beta = beta != null && (beta.equalsIgnoreCase("true") || beta.equalsIgnoreCase("yes") || beta.equals("1"));
        final Object req = m.get("requirements");
        final ArrayList<String> reqs = new ArrayList<>();
        if (req instanceof String) {
            for (String r : ((String) req).split(",")) {
                reqs.add(r.trim());
            }
        } else if (req instanceof List) {
            for (Object r : (List<?>) req) {
                reqs.add(String.valueOf(r).trim());
            }
        }
        for (String r : reqs) {
            if (r.isEmpty()) {
                continue;
            }
            if (!REQUIREMENT.matcher(r).matches() || info.requirements.size() >= 32) {
                throw invalid("bad requirement: " + printable(cap(r, 60)));
            }
            info.requirements.add(r);
        }
        info.description = resolvePlaceholders(info, info.description, kept);
    }

    /** {key} in the description from the plugin's strings (the phone's language, then English), as Elyx does it. */
    private static String resolvePlaceholders(Info info, String text, HashMap<String, byte[]> kept) {
        if (info.stringsPath == null || text.indexOf('{') < 0) {
            return text;
        }
        final String lang = Locale.getDefault().getLanguage();
        final HashMap<String, Object> local = new HashMap<>();
        final HashMap<String, Object> en = new HashMap<>();
        for (Map.Entry<String, byte[]> e : kept.entrySet()) {
            final String n = e.getKey();
            if (!(n.equals(info.stringsPath) || n.startsWith(info.stringsPath + "/"))) {
                continue;
            }
            final String base = n.substring(n.lastIndexOf('/') + 1);
            final int dot = base.lastIndexOf('.');
            if (dot < 0) {
                continue;
            }
            final String ext = base.substring(dot).toLowerCase(Locale.ROOT);
            if (!ext.equals(".yml") && !ext.equals(".yaml") && !ext.equals(".json")) {
                continue;
            }
            final String stem = base.substring(0, dot);
            final String locale = stem.contains("_") ? stem.substring(stem.lastIndexOf('_') + 1) : "en";
            try {
                if (locale.equals(lang)) {
                    local.putAll(parseMapping(n, e.getValue()));
                } else if (locale.equals("en")) {
                    en.putAll(parseMapping(n, e.getValue()));
                }
            } catch (ElyxException ignore) {
            }
        }
        final Matcher matcher = PLACEHOLDER.matcher(text);
        final StringBuffer sb = new StringBuffer();
        while (matcher.find()) {
            Object v = local.get(matcher.group(1));
            if (!(v instanceof String)) {
                v = en.get(matcher.group(1));
            }
            matcher.appendReplacement(sb, Matcher.quoteReplacement(v instanceof String ? (String) v : matcher.group(1)));
        }
        matcher.appendTail(sb);
        return cap(sb.toString(), 4096);
    }

    /**
     * A bundled wheel: anything but executable or opaque code may be in it (certifi's .pem, .mo catalogs, html/css,
     * data files without an extension...): refused are native / compiled files (by name and by magic), .dex, .pth
     * (path hooks), nested archives, pip's .data folder (scripts installed elsewhere), sources that are not strict
     * UTF-8, and .pyc / .pyo without their source (with one, they are skipped like __pycache__).
     */
    private static void readWheel(Info info, String path, String folder, byte[] data, Budget budget, Budget pyBudget,
                                  boolean keepSources, Sink sink) throws IOException, ElyxException {
        final Directory dir;
        try {
            dir = readDirectory(new BytesSource(data));
        } catch (ElyxException e) {
            throw new ElyxException(e.code, path + ": " + e.detail);
        }
        for (Entry e : dir.entries) {
            if (e.dir || skipped(dir, e.name)) {
                continue;
            }
            final String shown = path + "!/" + e.name;
            final String lower = e.name.toLowerCase(Locale.ROOT);
            final int slash = e.name.indexOf('/');
            if (slash > 0 && e.name.substring(0, slash).endsWith(".data")) {
                throw new ElyxException(ERROR_NATIVE, shown);
            }
            if (lower.endsWith(".pyc") || lower.endsWith(".pyo")) {
                throw new ElyxException(ERROR_PYC, shown);
            }
            if (endsWithAny(lower, NATIVE_EXT) || lower.endsWith(".dex") || lower.endsWith(".pth") || lower.endsWith(".whl")) {
                throw new ElyxException(ERROR_NATIVE, shown);
            }
            final byte[] bytes;
            try {
                bytes = readEntry(new BytesSource(data), dir, e, budget);
            } catch (ElyxException ex) {
                throw new ElyxException(ex.code, path + ": " + ex.detail);
            }
            if (bytes.length >= 4 && (bytes[0] == 0x7F && bytes[1] == 'E' && bytes[2] == 'L' && bytes[3] == 'F'
                || bytes[0] == 'd' && bytes[1] == 'e' && bytes[2] == 'x' && bytes[3] == '\n') || zipMagic(bytes)) {
                throw new ElyxException(ERROR_NATIVE, shown);
            }
            if (lower.endsWith(".py")) {
                checkSource(shown, bytes, pyBudget);
                if (keepSources) {
                    info.sources.put(shown, bytes);
                }
            }
            if (sink != null) {
                sink.file(WHEELS_DIR + "/" + folder + "/" + e.name, bytes);
            }
        }
    }

    private static String str(Object o) {
        return o instanceof String ? (String) o : null;
    }

    private static String orEmpty(String s) {
        return s == null ? "" : s;
    }

    private static String cap(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static String capOrNull(String s, int max) {
        return s == null || s.trim().isEmpty() ? null : cap(s.trim(), max);
    }
    // endregion

    // region Unpacking

    public static String sha256(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            final MessageDigest md = MessageDigest.getInstance("SHA-256");
            final byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) {
                md.update(buf, 0, r);
            }
            return hex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String sha256(byte[] data) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(byte[] d) {
        final StringBuilder sb = new StringBuilder(d.length * 2);
        for (byte b : d) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    public static File baseDir(File pluginsDir, String id) {
        return new File(new File(pluginsDir, EXTRACT_DIR), id);
    }

    /**
     * Unpacks the installed archive to {@code <plugins>/.elyx/<id>/<sha256[:16]>/} and returns that folder. The archive is
     * validated again while it is unpacked (same limits), written into a temporary folder and renamed into place when
     * complete, with {@link #META_FILE} describing it for the Python runtime. An existing folder is reused only when
     * every file in it is exactly what its manifest lists (nothing changed, added or removed).
     *
     * @param expectedSha the SHA-256 the user accepted: a different archive on disk is not unpacked
     */
    public static File extract(File archive, File pluginsDir, String id, String expectedSha) throws IOException, ElyxException {
        if (id == null || !ID.matcher(id).matches()) {
            throw invalid("bad plugin id");
        }
        final String sha = sha256(archive);
        if (expectedSha != null && !expectedSha.equals(sha)) {
            throw new ElyxException(ERROR_CHANGED, "the archive changed on disk");
        }
        final File base = baseDir(pluginsDir, id);
        if (isLink(new File(pluginsDir, EXTRACT_DIR)) || isLink(base)) {
            // the unpack folder replaced by a link (to somewhere the plugin guard does not protect): never written through
            throw invalid("the plugins' unpack folder is a link");
        }
        final File dest = new File(base, sha.substring(0, 16));
        if (dest.isDirectory() && verifyExtraction(dest, sha)) {
            return dest;
        }
        if (!base.isDirectory() && !base.mkdirs()) {
            throw new IOException("can't create " + base);
        }
        final File tmp = new File(base, ".tmp-" + sha.substring(0, 16) + "-" + System.nanoTime());
        if (!tmp.mkdirs()) {
            throw new IOException("can't create " + tmp);
        }
        final String tmpRoot = tmp.getCanonicalPath() + File.separator;
        final LinkedHashMap<String, Object[]> manifest = new LinkedHashMap<>();
        try {
            final Info info = process(archive, (path, data) -> {
                final File out = new File(tmp, path.replace('/', File.separatorChar));
                // the names were checked already; this only makes sure nothing above lets a path out of the root
                if (!out.getCanonicalPath().startsWith(tmpRoot) || out.exists()) {
                    throw new IOException("bad path " + path);
                }
                final File parent = out.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                    throw new IOException("can't create " + parent);
                }
                try (OutputStream os = new FileOutputStream(out)) {
                    os.write(data);
                }
                manifest.put(path, new Object[]{(long) data.length, sha256(data)});
            }, true);
            if (!sha.equals(info.sha256) || !id.equals(info.id)) {
                throw new ElyxException(ERROR_CHANGED, "the archive changed on disk");
            }
            writeMeta(new File(tmp, META_FILE), info, manifest);
            if (dest.exists()) {
                deleteTree(dest);
            }
            if (!tmp.renameTo(dest)) {
                throw new IOException("can't move the unpacked plugin into place");
            }
            return dest;
        } catch (IOException | ElyxException | RuntimeException e) {
            deleteTree(tmp);
            throw e;
        }
    }

    private static void writeMeta(File file, Info info, LinkedHashMap<String, Object[]> manifest) throws IOException {
        try {
            final JSONObject o = new JSONObject();
            o.put("v", 1);
            o.put("id", info.id);
            o.put("sha256", info.sha256);
            o.put("entry", info.entry);
            o.put("assets", info.assetsDir != null ? info.assetsDir : JSONObject.NULL);
            o.put("strings", info.stringsPath != null ? info.stringsPath : JSONObject.NULL);
            final JSONArray wheels = new JSONArray();
            for (String folder : info.wheels.values()) {
                wheels.put(WHEELS_DIR + "/" + folder);
            }
            o.put("wheels", wheels);
            final JSONObject meta = new JSONObject();
            meta.put("id", info.id);
            meta.put("name", info.name);
            meta.put("description", info.description);
            meta.put("author", info.author);
            meta.put("version", info.version);
            meta.put("icon", info.icon != null ? info.icon : JSONObject.NULL);
            meta.put("app_version", info.appVersion != null ? info.appVersion : info.minVersion != null ? ">=" + info.minVersion : JSONObject.NULL);
            meta.put("min_version", info.minVersion != null ? info.minVersion : JSONObject.NULL);
            meta.put("sdk_version", info.sdkVersion != null ? info.sdkVersion : JSONObject.NULL);
            meta.put("category", info.category != null ? info.category : JSONObject.NULL);
            meta.put("beta", info.beta);
            meta.put("requirements", new JSONArray(info.requirements));
            o.put("metainfo", meta);
            final JSONObject refmap = new JSONObject();
            for (Map.Entry<String, String> e : info.refmap.entrySet()) {
                refmap.put(e.getKey(), e.getValue());
            }
            o.put("refmap", refmap);
            final JSONObject files = new JSONObject();
            for (Map.Entry<String, Object[]> e : manifest.entrySet()) {
                files.put(e.getKey(), new JSONArray().put(e.getValue()[0]).put(e.getValue()[1]));
            }
            o.put("files", files);
            try (OutputStream os = new FileOutputStream(file)) {
                os.write(o.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (org.json.JSONException e) {
            throw new IOException(e);
        }
    }

    /** Every regular file under {@code dir} (relative "/" paths), or null when a link or something odd is there. */
    private static ArrayList<String> listTree(File root) throws IOException {
        final ArrayList<String> out = new ArrayList<>();
        final ArrayList<File> stack = new ArrayList<>();
        stack.add(root);
        final String rootPath = root.getCanonicalPath();
        while (!stack.isEmpty()) {
            final File d = stack.remove(stack.size() - 1);
            final File[] children = d.listFiles();
            if (children == null) {
                return null;
            }
            for (File c : children) {
                if (isLink(c)) {
                    return null;
                }
                if (c.isDirectory()) {
                    stack.add(c);
                } else if (c.isFile()) {
                    out.add(c.getCanonicalPath().substring(rootPath.length() + 1).replace(File.separatorChar, '/'));
                } else {
                    return null;
                }
            }
        }
        return out;
    }

    private static boolean isLink(File f) throws IOException {
        final File parent = f.getParentFile();
        if (parent == null) {
            return false;
        }
        final File inCanonicalParent = new File(parent.getCanonicalFile(), f.getName());
        return !inCanonicalParent.getCanonicalFile().equals(inCanonicalParent.getAbsoluteFile());
    }

    static boolean verifyExtraction(File dest, String sha) {
        try {
            final File metaFile = new File(dest, META_FILE);
            if (!metaFile.isFile() || metaFile.length() > 8L * 1024 * 1024) {
                return false;
            }
            final JSONObject o;
            try (InputStream in = new FileInputStream(metaFile)) {
                final ByteArrayOutputStream b = new ByteArrayOutputStream();
                final byte[] buf = new byte[8192];
                int r;
                while ((r = in.read(buf)) > 0) {
                    b.write(buf, 0, r);
                }
                o = new JSONObject(new String(b.toByteArray(), StandardCharsets.UTF_8));
            }
            if (o.optInt("v") != 1 || !sha.equals(o.optString("sha256"))) {
                return false;
            }
            final JSONObject files = o.getJSONObject("files");
            final ArrayList<String> present = listTree(dest);
            if (present == null || present.size() != files.length() + 1) {
                return false;
            }
            for (String path : present) {
                if (path.equals(META_FILE)) {
                    continue;
                }
                final JSONArray want = files.optJSONArray(path);
                final File f = new File(dest, path.replace('/', File.separatorChar));
                if (want == null || want.getLong(0) != f.length()) {
                    return false;
                }
                if (!want.getString(1).equals(sha256(f))) {
                    return false;
                }
            }
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    /** After a successful load: the unpacked copies of older versions of the plugin go. */
    public static void cleanupOld(File pluginsDir, String id, File keep) {
        final File[] children = baseDir(pluginsDir, id).listFiles();
        if (children == null) {
            return;
        }
        for (File c : children) {
            if (keep == null || !c.getName().equals(keep.getName())) {
                deleteTree(c);
            }
        }
    }

    /** Uninstall (or a plugin of that id in another format): everything unpacked for it. */
    public static void deleteAll(File pluginsDir, String id) {
        if (id != null && ID.matcher(id).matches()) {
            deleteTree(baseDir(pluginsDir, id));
        }
    }

    /** Deletes a folder without following links out of it. */
    static void deleteTree(File f) {
        if (f == null || !f.exists() && !isDanglingLink(f)) {
            return;
        }
        try {
            if (f.isDirectory() && !isLink(f)) {
                final File[] children = f.listFiles();
                if (children != null) {
                    for (File c : children) {
                        deleteTree(c);
                    }
                }
            }
        } catch (IOException ignore) {
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private static boolean isDanglingLink(File f) {
        try {
            return isLink(f);
        } catch (IOException e) {
            return false;
        }
    }
    // endregion

    /** For the file list / delete: the canonical installed name of an archive. */
    public static String installedName(String id) {
        return id + INSTALLED_EXT;
    }

    /** Unmodifiable view helper used by tests. */
    static List<String> names(Directory d) {
        final ArrayList<String> out = new ArrayList<>();
        for (Entry e : d.entries) {
            out.add(e.name);
        }
        return Collections.unmodifiableList(out);
    }
}
