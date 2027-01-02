/*
 * This is the source code of Solegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */

package com.solegram.messenger;

import android.text.TextUtils;

import org.telegram.messenger.MessageObject;
import org.telegram.messenger.utils.tlutils.TLKeyboardHelper;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_iv;
import org.telegram.tgnet.tl.TL_keyboard;
import org.telegram.tlgen.*;

import java.util.ArrayList;

/**
 * Everything a message says, for the message filters: its text (a formatted message has none of its own, only
 * blocks), what it shows besides the text (buttons, a poll, a link preview, a file name...) and where its links go.
 */
final class SolegramMessageText {

    private SolegramMessageText() {
    }

    /** More than the filters read anyway: no need to walk a whole article. */
    private static final int MAX = 64 * 1024;
    private static final int MAX_DEPTH = 24;

    /** The text or caption; of a formatted message all its blocks, one per line (its start and its end when it is long). */
    static String text(TLRPC.Message msg) {
        if (msg.rich_message == null) {
            return msg.message;
        }
        final Walker w = new Walker();
        w.blocks(msg.rich_message.blocks, 0);
        String rich = w.text.toString();
        if (!TextUtils.isEmpty(msg.message)) {
            rich = msg.message + "\n" + rich;
        }
        final int max = SolegramFilterEngine.MAX_TEXT;
        if (rich.length() > max) {
            // an ad's mark stands at the end
            final int tail = max / 4;
            rich = rich.substring(0, max - tail - 1) + "\n" + rich.substring(rich.length() - tail);
        }
        return rich;
    }

    /** What is shown besides the text, one per line, or null. */
    static String labels(TLRPC.Message msg) {
        final StringBuilder sb = new StringBuilder();
        if (msg.reply_markup instanceof TLRPC.TL_replyInlineMarkup) {
            for (TL_keyboard.KeyboardInlineButtonRow row : ((TLRPC.TL_replyInlineMarkup) msg.reply_markup).rows) {
                for (TL_keyboard.KeyboardInlineButton button : row.buttons) {
                    line(sb, button.text);
                }
            }
        }
        final TLRPC.MessageMedia media = MessageObject.getMedia(msg);
        if (media instanceof TLRPC.TL_messageMediaPoll) {
            final TLGen_Poll poll = ((TLRPC.TL_messageMediaPoll) media).poll;
            if (poll != null) {
                line(sb, poll.question);
                for (TLRPC.PollAnswer answer : poll.answers) {
                    line(sb, answer.text);
                }
            }
        } else if (media instanceof TLRPC.TL_messageMediaToDo) {
            final TLGen_TodoList todo = ((TLRPC.TL_messageMediaToDo) media).todo;
            if (todo != null) {
                line(sb, todo.title);
                for (TLGen_TodoItem item : todo.list) {
                    line(sb, item.title);
                }
            }
        } else if (media != null) {
            if (media.webpage != null) {
                line(sb, media.webpage.site_name);
                line(sb, media.webpage.title);
                line(sb, media.webpage.description);
            }
            if (media.game != null) {
                line(sb, media.game.title);
                line(sb, media.game.description);
            }
            if (media.document != null) {
                String file = null;
                for (TLRPC.DocumentAttribute attribute : media.document.attributes) {
                    if (attribute instanceof TLRPC.TL_documentAttributeFilename) {
                        file = attribute.file_name;
                    } else if (attribute instanceof TLRPC.TL_documentAttributeAudio) {
                        line(sb, attribute.title);
                        line(sb, attribute.performer);
                    } else if (attribute instanceof TLRPC.TL_documentAttributeVideo || attribute instanceof TLRPC.TL_documentAttributeSticker
                        || attribute instanceof TLRPC.TL_documentAttributeAnimated || attribute instanceof TLRPC.TL_documentAttributeCustomEmoji) {
                        // "video.mp4", "sticker.webp": a name nobody sees
                        file = null;
                        break;
                    }
                }
                line(sb, file);
            }
            // an invoice, a place, a contact
            line(sb, media.title);
            line(sb, media.description);
            line(sb, media.address);
            if (!TextUtils.isEmpty(media.first_name) || !TextUtils.isEmpty(media.last_name)) {
                line(sb, ((media.first_name == null ? "" : media.first_name) + " " + (media.last_name == null ? "" : media.last_name)).trim());
            }
            line(sb, media.phone_number);
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    /** Link targets the text does not show: text links, buttons, the link preview; one per line, or null. */
    static String urls(TLRPC.Message msg) {
        final StringBuilder sb = new StringBuilder();
        if (msg.entities != null) {
            for (int i = 0, n = msg.entities.size(); i < n; i++) {
                final TLRPC.MessageEntity entity = msg.entities.get(i);
                if (entity instanceof TLRPC.TL_messageEntityTextUrl) {
                    line(sb, entity.url);
                }
            }
        }
        if (msg.reply_markup instanceof TLRPC.TL_replyInlineMarkup) {
            for (TL_keyboard.KeyboardInlineButtonRow row : ((TLRPC.TL_replyInlineMarkup) msg.reply_markup).rows) {
                for (TL_keyboard.KeyboardInlineButton button : row.buttons) {
                    final TL_keyboard.TL_inlineButtonTypeUrl url = TLKeyboardHelper.getType(button, TL_keyboard.TL_inlineButtonTypeUrl.class);
                    if (url != null) {
                        line(sb, url.url);
                    }
                    final TL_keyboard.TL_inlineButtonTypeUrlAuth auth = TLKeyboardHelper.getType(button, TL_keyboard.TL_inlineButtonTypeUrlAuth.class);
                    if (auth != null) {
                        line(sb, auth.url);
                    }
                    final TL_keyboard.TL_inlineButtonTypeWebView web = TLKeyboardHelper.getType(button, TL_keyboard.TL_inlineButtonTypeWebView.class);
                    if (web != null) {
                        line(sb, web.url);
                    }
                }
            }
        }
        if (msg.media instanceof TLRPC.TL_messageMediaWebPage && msg.media.webpage != null) {
            line(sb, msg.media.webpage.url);
        }
        if (msg.rich_message != null) {
            final Walker w = new Walker();
            w.blocks(msg.rich_message.blocks, 0);
            if (w.urls.length() > 0) {
                line(sb, w.urls.toString());
            }
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    /**
     * Changes when what the filters read in a message may have changed. The edit date alone does not tell: a bot may
     * edit twice in one second, and a link preview comes later without any edit.
     */
    static int stamp(TLRPC.Message msg) {
        int h = msg.edit_date;
        h = h * 31 + (msg.message == null ? 0 : msg.message.hashCode());
        h = h * 31 + (msg.rich_message == null ? 0 : System.identityHashCode(msg.rich_message));
        if (msg.media != null && msg.media.webpage != null) {
            h = h * 31 + Long.hashCode(msg.media.webpage.id) + (TextUtils.isEmpty(msg.media.webpage.url) ? 0 : 1);
        }
        if (msg.reply_markup instanceof TLRPC.TL_replyInlineMarkup) {
            h = h * 31 + ((TLRPC.TL_replyInlineMarkup) msg.reply_markup).rows.size();
        }
        return h;
    }

    private static void line(StringBuilder sb, TLRPC.TL_textWithEntities text) {
        if (text != null) {
            line(sb, text.text);
        }
    }

    private static void line(StringBuilder sb, String s) {
        if (TextUtils.isEmpty(s)) {
            return;
        }
        if (sb.length() > 0) {
            sb.append('\n');
        }
        sb.append(s);
    }

    /** Collects the text and the link targets of a formatted message. */
    private static final class Walker {
        final StringBuilder text = new StringBuilder();
        final StringBuilder urls = new StringBuilder();

        void blocks(ArrayList<TL_iv.PageBlock> blocks, int depth) {
            if (blocks == null) {
                return;
            }
            for (int i = 0, n = blocks.size(); i < n; i++) {
                block(blocks.get(i), depth + 1);
            }
        }

        private void block(TL_iv.PageBlock block, int depth) {
            if (block == null || depth > MAX_DEPTH || text.length() > MAX) {
                return;
            }
            paragraph(block.text);
            if (block.caption != null) {
                paragraph(block.caption.text);
                paragraph(block.caption.credit);
            }
            if (block instanceof TL_iv.pageBlockGroup) {
                blocks(((TL_iv.pageBlockGroup) block).blocks, depth);
            } else if (block instanceof TL_iv.pageBlockButtonRow) {
                final ArrayList<TL_keyboard.PageButton> buttons = ((TL_iv.pageBlockButtonRow) block).buttons;
                if (buttons != null) {
                    for (TL_keyboard.PageButton button : buttons) {
                        if (button != null) {
                            paragraph(button.text);
                            button(button.type);
                        }
                    }
                }
            } else if (block instanceof TL_iv.pageBlockBlockquote) {
                paragraph(((TL_iv.pageBlockBlockquote) block).caption);
            } else if (block instanceof TL_iv.pageBlockPullquote) {
                paragraph(((TL_iv.pageBlockPullquote) block).caption);
            } else if (block instanceof TL_iv.pageBlockBlockquoteBlocks) {
                blocks(((TL_iv.pageBlockBlockquoteBlocks) block).blocks, depth);
                paragraph(((TL_iv.pageBlockBlockquoteBlocks) block).caption);
            } else if (block instanceof TL_iv.pageBlockDetails) {
                paragraph(((TL_iv.pageBlockDetails) block).title);
                blocks(((TL_iv.pageBlockDetails) block).blocks, depth);
            } else if (block instanceof TL_iv.pageBlockList) {
                final TL_iv.pageBlockList list = (TL_iv.pageBlockList) block;
                if (list.items != null) {
                    for (TLGen_PageListItem item : list.items) {
                        if (item instanceof TLGen_PageListItem_pageListItemText) {
                            paragraph(((TLGen_PageListItem_pageListItemText) item).text);
                        } else if (item instanceof TLGen_PageListItem_pageListItemBlocks) {
                            blocks(((TLGen_PageListItem_pageListItemBlocks) item).blocks, depth);
                        }
                    }
                }
            } else if (block instanceof TL_iv.pageBlockOrderedList) {
                final TL_iv.pageBlockOrderedList list = (TL_iv.pageBlockOrderedList) block;
                if (list.items != null) {
                    for (TLGen_PageListOrderedItem item : list.items) {
                        if (item instanceof TLGen_PageListOrderedItem_pageListOrderedItemText) {
                            paragraph(((TLGen_PageListOrderedItem_pageListOrderedItemText) item).text);
                        } else if (item instanceof TLGen_PageListOrderedItem_pageListOrderedItemBlocks) {
                            blocks(((TLGen_PageListOrderedItem_pageListOrderedItemBlocks) item).blocks, depth);
                        }
                    }
                }
            } else if (block instanceof TL_iv.pageBlockTable) {
                final TL_iv.pageBlockTable table = (TL_iv.pageBlockTable) block;
                paragraph(table.title);
                if (table.rows != null) {
                    for (TLGen_PageTableRow row : table.rows) {
                        if (row == null || row.cells == null) {
                            continue;
                        }
                        // a row is one line (a line per cell looked like a spam message of near-empty lines)
                        boolean first = true;
                        for (TLGen_PageTableCell cell : row.cells) {
                            if (cell == null || cell.text == null) {
                                continue;
                            }
                            if (first) {
                                paragraph(cell.text);
                                first = false;
                            } else {
                                text.append(' ');
                                rich(cell.text, 0);
                            }
                        }
                    }
                }
            } else if (block instanceof TL_iv.pageBlockCollage) {
                blocks(((TL_iv.pageBlockCollage) block).items, depth);
            } else if (block instanceof TL_iv.pageBlockSlideshow) {
                blocks(((TL_iv.pageBlockSlideshow) block).items, depth);
            }
        }

        private void paragraph(TL_iv.RichText t) {
            if (t == null) {
                return;
            }
            if (text.length() > 0 && text.charAt(text.length() - 1) != '\n') {
                text.append('\n');
            }
            rich(t, 0);
        }

        private void rich(TL_iv.RichText t, int depth) {
            if (t == null || depth > MAX_DEPTH || text.length() > MAX) {
                return;
            }
            if (t instanceof TL_iv.textPlain) {
                // its own "text" is the string
                final String s = ((TL_iv.textPlain) t).text;
                if (s != null) {
                    text.append(s);
                }
                return;
            }
            if (t instanceof TL_iv.textUrl) {
                line(urls, t.url);
            } else if (t instanceof TL_iv.textButton) {
                button(((TL_iv.textButton) t).type);
            } else if (t instanceof TL_iv.textCustomEmoji) {
                final String alt = ((TL_iv.textCustomEmoji) t).alt;
                if (alt != null) {
                    text.append(alt);
                }
            }
            if (t instanceof TL_iv.textDiff) {
                rich(((TL_iv.textDiff) t).text, depth + 1);
            } else {
                rich(t.text, depth + 1);
            }
            if (t.texts != null) {
                for (int i = 0, n = t.texts.size(); i < n; i++) {
                    rich(t.texts.get(i), depth + 1);
                }
            }
        }

        private void button(TL_keyboard.InlineButtonType type) {
            if (type instanceof TL_keyboard.TL_inlineButtonTypeUrl) {
                line(urls, ((TL_keyboard.TL_inlineButtonTypeUrl) type).url);
            } else if (type instanceof TL_keyboard.TL_inlineButtonTypeUrlAuth) {
                line(urls, ((TL_keyboard.TL_inlineButtonTypeUrlAuth) type).url);
            } else if (type instanceof TL_keyboard.TL_inlineButtonTypeWebView) {
                line(urls, ((TL_keyboard.TL_inlineButtonTypeWebView) type).url);
            }
        }
    }
}
