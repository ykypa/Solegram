/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

import androidx.annotation.Nullable;

import com.solegram.messenger.ui.SolegramSignatureSheet;

import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.BulletinFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/**
 * A signature sent in a chat: a small «.sgsign» file (JSON: the signature in {@link SolegramSignature}'s format, and
 * who drew it unless it was sent anonymously) with a picture of it as the document's thumbnail. Tapping it opens a
 * sheet where the receiver places it on their own profile header (place and size are theirs to choose).
 */
public final class SolegramSignatureShare {

    public static final String EXTENSION = ".sgsign";
    public static final String DIR = "sg_signs";
    public static final String FORMAT = "solegram-signature";
    public static final int MAX_BYTES = 16 * 1024;

    private SolegramSignatureShare() {
    }

    public static boolean isSignatureFile(@Nullable String name) {
        return name != null && name.toLowerCase(java.util.Locale.ROOT).endsWith(EXTENSION);
    }

    /** A received signature file: the signature and who it says drew it (0 = anonymous). */
    public static final class Received {
        public final String text;
        public final SolegramSignature.Sig sig;
        public final long from;
        public final String fromName;

        Received(String text, SolegramSignature.Sig sig, long from, String fromName) {
            this.text = text;
            this.sig = sig;
            this.from = from;
            this.fromName = fromName;
        }
    }

    // region Writing / sending

    /** Writes the file into cache/sg_signs (allowed out of the app's folder for this run). */
    @Nullable
    static File write(int account, String sigText, boolean anonymous) {
        try {
            if (SolegramSignature.decode(sigText) == null) {
                return null;
            }
            final JSONObject o = new JSONObject();
            o.put("format", FORMAT);
            o.put("v", 1);
            o.put("sig", sigText);
            if (!anonymous) {
                final TLRPC.User me = UserConfig.getInstance(account).getCurrentUser();
                if (me != null) {
                    o.put("from", me.id);
                    o.put("name", UserObject.getUserName(me));
                }
            }
            final File dir = new File(ApplicationLoader.applicationContext.getCacheDir(), DIR);
            dir.mkdirs();
            // a name of its own per send: the sender's message keeps pointing at its file
            final String base = LocaleController.getString(R.string.SG_SignatureFileName).replaceAll("[\\\\/:*?\"<>|\\n]", "_");
            final File f = new File(dir, base + " " + Long.toString(System.currentTimeMillis() % 2176782336L, 36) + EXTENSION);
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(o.toString().getBytes(StandardCharsets.UTF_8));
            }
            SolegramOwnFiles.allow(f);
            return f;
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }

    /** Sends the drawn signature into the chat (reply / topic / paid messages as for any file). */
    public static void send(ChatActivity chat, String sigText, boolean anonymous) {
        if (chat == null || chat.getParentActivity() == null) {
            return;
        }
        final File f = write(chat.getCurrentAccount(), sigText, anonymous);
        if (f == null) {
            BulletinFactory.of(chat).createErrorBulletin(LocaleController.getString(R.string.SG_SignatureTooBig)).show();
            return;
        }
        final ArrayList<String> files = new ArrayList<>();
        files.add(f.getAbsolutePath());
        final boolean waits = AlertsCreator.ensurePaidMessageConfirmation(chat.getCurrentAccount(), chat.getDialogId(), 1,
            payStars -> chat.didSelectFiles(files, null, null, new ArrayList<>(), true, 0, 0, 0, false, payStars));
        if (!waits) {
            chat.didSelectFiles(files, null, null, new ArrayList<>(), true, 0, 0, 0, false, 0);
        }
    }

    /** The thumbnail for a «.sgsign» being sent (null: not one / broken). Called on the sending thread. */
    @Nullable
    public static Bitmap thumbFor(File f) {
        final Received r = read(f);
        return r == null ? null : picture(r.sig, 320);
    }

    /** The signature alone on a soft card that its ink shows on (JPEG has no transparency). */
    @Nullable
    public static Bitmap picture(SolegramSignature.Sig sig, int width) {
        try {
            float lum = 0;
            int n = 0;
            for (SolegramSignature.Stroke st : sig.strokes) {
                lum += (0.299f * Color.red(st.color) + 0.587f * Color.green(st.color) + 0.114f * Color.blue(st.color)) / 255f;
                n++;
            }
            final boolean lightInk = n > 0 && lum / n > 0.6f;
            final float aspect = Math.max(0.18f, Math.min(1f, sig.aspect));
            final int height = Math.max(40, Math.round(width * Math.max(0.42f, aspect + 0.16f)));
            final Bitmap b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            final Canvas c = new Canvas(b);
            c.drawColor(lightInk ? 0xFF262A33 : 0xFFF3F1EC);
            // the signature fills ~86% of the width, centred
            final SolegramSignature.Sig s = sig.copy();
            final float box = width * 0.86f;
            final float boxH = box * s.aspect;
            final float scale = boxH > height * 0.84f ? height * 0.84f / boxH : 1f;
            s.size = scale * 0.86f;
            s.dx = 0;
            s.dy = 0;
            SolegramSignature.draw(c, s, width, width / 2f, height / 2f, 1f, new Paint(Paint.ANTI_ALIAS_FLAG));
            return b;
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }
    // endregion

    // region Reading / opening

    @Nullable
    public static Received read(File f) {
        if (f == null || !f.isFile() || f.length() <= 0 || f.length() > MAX_BYTES) {
            return null;
        }
        try (FileInputStream in = new FileInputStream(f)) {
            final byte[] b = new byte[(int) f.length()];
            int off = 0;
            while (off < b.length) {
                final int r = in.read(b, off, b.length - off);
                if (r < 0) {
                    break;
                }
                off += r;
            }
            final JSONObject o = new JSONObject(new String(b, 0, off, StandardCharsets.UTF_8));
            if (!FORMAT.equals(o.optString("format")) || o.optInt("v", 0) != 1) {
                return null;
            }
            final String text = o.optString("sig", "");
            if (text.isEmpty() || text.length() > SolegramSignature.MAX_CHARS) {
                return null;
            }
            final SolegramSignature.Sig sig = SolegramSignature.decode(text);
            if (sig == null) {
                return null;
            }
            return new Received(text, sig, Math.max(0, o.optLong("from", 0)), o.optString("name", ""));
        } catch (Throwable e) {
            return null;
        }
    }

    /** The downloaded file of a message (attachPath for an own one, else the loaded file), or null. */
    @Nullable
    public static File fileOf(int account, MessageObject message) {
        if (message == null || message.messageOwner == null) {
            return null;
        }
        if (message.messageOwner.attachPath != null && !message.messageOwner.attachPath.isEmpty()) {
            final File f = new File(message.messageOwner.attachPath);
            if (f.exists()) {
                return f;
            }
        }
        final File f = FileLoader.getInstance(account).getPathToMessage(message.messageOwner);
        return f != null && f.exists() ? f : null;
    }

    /**
     * Who drew it, as far as can be trusted: the file's author only when it is the message's sender (or the original
     * sender of a forward); a file naming someone else is shown as anonymous.
     */
    @Nullable
    public static SolegramSignature.Author authorOf(int account, MessageObject message, Received r) {
        if (r.from <= 0 || message == null || message.messageOwner == null) {
            return new SolegramSignature.Author(0, null);
        }
        if (r.from == UserConfig.getInstance(account).getClientUserId() && message.getFromChatId() == r.from) {
            return null; // the person's own drawing, sent to themselves
        }
        long sender = message.getFromChatId();
        long original = 0;
        final TLRPC.MessageFwdHeader fwd = message.messageOwner.fwd_from;
        if (fwd != null && fwd.from_id instanceof TLRPC.TL_peerUser) {
            original = fwd.from_id.user_id;
        }
        if (r.from != sender && r.from != original) {
            return new SolegramSignature.Author(0, null);
        }
        final TLRPC.User u = MessagesController.getInstance(account).getUser(r.from);
        return new SolegramSignature.Author(r.from, u != null ? UserObject.getUserName(u) : r.fromName);
    }

    /** Tap on a «.sgsign» in a chat: the sheet to put it on the own profile. False: not a usable signature file. */
    public static boolean open(BaseFragment fragment, MessageObject message, File f) {
        if (fragment == null || fragment.getParentActivity() == null) {
            return false;
        }
        final Received r = read(f);
        if (r == null) {
            BulletinFactory.of(fragment).createErrorBulletin(LocaleController.getString(R.string.SG_SignatureBroken)).show();
            return true;
        }
        final int account = fragment.getCurrentAccount();
        SolegramSignatureSheet.showReceived(fragment.getParentActivity(), account, fragment.getResourceProvider(),
            r.sig, authorOf(account, message, r));
        return true;
    }
    // endregion
}
