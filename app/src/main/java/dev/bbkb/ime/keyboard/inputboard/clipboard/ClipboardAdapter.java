package dev.bbkb.ime.keyboard.inputboard.clipboard;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import dev.bbkb.ime.R;
import dev.bbkb.ime.databinding.ClipDataHeaderBinding;
import dev.bbkb.ime.keyboard.KeyboardColorManager;
import dev.bbkb.ime.keyboard.KeyboardView;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The clipboard board's list: section headers and clip rows. Tap pastes; long-press and overflow
 * open {@link ClipboardEntryMenu}. "Show full text" is handled here, other actions go to the
 * {@link ClipboardActionCallback}. Link previews are keyed by entry id and rebound with
 * {@link #PAYLOAD_PREVIEW}, as are image rows' thumbnails, keyed by file name.
 */
public class ClipboardAdapter extends ListAdapter<ClipboardItem, RecyclerView.ViewHolder>
        implements ClipboardWebImageProvider.Listener {

    /** Partial rebind: the row's link preview or image thumbnail arrived. */
    static final Object PAYLOAD_PREVIEW = new Object();

    /** How a built row menu is put on screen; replaced in tests, where nothing can be shown. */
    interface MenuLauncher {
        void show(PopupMenu menu);
    }

    private static final DiffUtil.ItemCallback<ClipboardItem> DIFF =
            new DiffUtil.ItemCallback<ClipboardItem>() {
                @Override
                public boolean areItemsTheSame(@NonNull ClipboardItem a, @NonNull ClipboardItem b) {
                    return a.getStableId() == b.getStableId();
                }

                @Override
                public boolean areContentsTheSame(@NonNull ClipboardItem a, @NonNull ClipboardItem b) {
                    return a.equals(b);
                }
            };

    private static final int COLLAPSED_MAX_LINES = 3;

    private static final int ICON_SIZE_DP = 40;

    /** An image row's picture is all it has to tell it apart, so it is larger than an icon. */
    static final int IMAGE_SIZE_DP = 64;

    /**
     * Most of a clip a row draws: a TextView measures the whole first paragraph it is handed, so a
     * long clip would cost its full length on every bind. Pasting always uses the whole clip.
     */
    static final int COLLAPSED_MAX_CHARS = 1_000;
    static final int EXPANDED_MAX_CHARS = 20_000;

    /** The start of {@code text} a row shows, ending in an ellipsis when it was cut. */
    static String shownText(String text, boolean expanded) {
        int max = expanded ? EXPANDED_MAX_CHARS : COLLAPSED_MAX_CHARS;
        if (text.length() <= max) {
            return text;
        }
        int end = Character.isHighSurrogate(text.charAt(max - 1)) ? max - 1 : max;
        return text.substring(0, end) + "\u2026";
    }

    private final ClipboardWebImageProvider imageProvider;

    private final String passwordKeeperAddText;

    private final String passwordKeeperMaskText;

    /** Rows the user expanded with "Show full text". Cleared each time the board opens. */
    private final Set<Long> expandedIds = new HashSet<>();

    private static final long NOTICE_MS = 4_000;

    private final String imageRowText;

    /** The image row saying that the field did not take it; {@link RecyclerView#NO_ID} for none. */
    private long noticeId = RecyclerView.NO_ID;

    private final Handler noticeHandler = new Handler(Looper.getMainLooper());

    private final Runnable clearNotice = () -> setNotice(RecyclerView.NO_ID);

    /** Null until the board supplies it; image rows then show an icon. */
    private ClipboardThumbnails thumbnails;

    private ClipboardActionCallback actionCallback;

    /** For deferring a notification out of a layout pass. */
    private RecyclerView attachedList;

    MenuLauncher menuLauncher = PopupMenu::show;

    ClipboardAdapter(Context context, ClipboardWebImageProvider imageProvider) {
        super(DIFF);
        setHasStableIds(true);
        this.imageProvider = imageProvider;
        this.passwordKeeperAddText = context.getString(R.string.clip_password_keeper_add);
        this.passwordKeeperMaskText = context.getString(R.string.clip_password_keeper_mask);
        this.imageRowText = context.getString(R.string.clipboard_image_row);
        imageProvider.setListener(this);
    }

    void setThumbnails(ClipboardThumbnails thumbnails) {
        this.thumbnails = thumbnails;
        thumbnails.setListener(this::onThumbnailReady);
    }

    public ClipboardWebImageProvider getImageProvider() {
        return this.imageProvider;
    }

    /** @param clipboardActionCallback receives the row actions */
    public void setActionCallback(ClipboardActionCallback clipboardActionCallback) {
        this.actionCallback = clipboardActionCallback;
    }

    @Override
    public long getItemId(int position) {
        return getItem(position).getStableId();
    }

    @Override
    public int getItemViewType(int position) {
        return getItem(position).viewType;
    }

    boolean isMasked(ClipEntry entry) {
        return entry.hasLabel(this.passwordKeeperAddText);
    }

    /** Board opening: collapse expanded rows and apply the link-preview setting, rebinding if needed. */
    void onBoardShown(boolean linkPreviewsEnabled) {
        boolean changed = !this.expandedIds.isEmpty() || this.imageProvider.isEnabled() != linkPreviewsEnabled;
        this.expandedIds.clear();
        this.imageProvider.setEnabled(linkPreviewsEnabled);
        if (changed) {
            notifyItemRangeChanged(0, getItemCount());
        }
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == ClipboardItem.TYPE_HEADER) {
            return new HeaderViewHolder(
                    inflater.inflate(R.layout.clipboard_section_header, parent, false));
        }
        ClipboardViewHolder holder =
                new ClipboardViewHolder(ClipDataHeaderBinding.inflate(inflater, parent, false));
        // The listeners read holder.boundEntry, so they survive rebinding and are set once here.
        holder.foreground.setOnClickListener(view -> {
            ClipEntry entry = holder.boundEntry;
            if (entry != null && this.actionCallback != null) {
                this.actionCallback.onPasteClip(entry);
            }
        });
        holder.foreground.setOnLongClickListener(view -> showMenu(holder));
        holder.overflowButton.setOnClickListener(view -> showMenu(holder));
        return holder;
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        ClipboardItem item = getItem(position);
        if (holder instanceof HeaderViewHolder) {
            ((HeaderViewHolder) holder).bind(item.headerTitle);
        } else if (item.entry != null) {
            bindClip((ClipboardViewHolder) holder, item.entry);
        }
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position,
            @NonNull List<Object> payloads) {
        ClipboardItem item = getItem(position);
        if (payloads.contains(PAYLOAD_PREVIEW) && holder instanceof ClipboardViewHolder
                && item.entry != null) {
            bindPreview((ClipboardViewHolder) holder, item.entry);
            return;
        }
        super.onBindViewHolder(holder, position, payloads);
    }

    private void bindClip(ClipboardViewHolder holder, ClipEntry entry) {
        holder.boundEntry = entry;
        boolean masked = isMasked(entry);
        boolean expanded = !masked && this.expandedIds.contains(entry.getId());
        String shown = masked ? this.passwordKeeperMaskText
                : entry.isImage() ? this.imageRowText : shownText(entry.getText(), expanded);

        TextView text = holder.dataTextView;
        text.setMaxLines(expanded ? Integer.MAX_VALUE : COLLAPSED_MAX_LINES);
        text.setEllipsize(expanded ? null : TextUtils.TruncateAt.END);
        // Describe what the row shows, so a masked password stays masked.
        holder.itemView.setContentDescription(shown);
        holder.pinGlyph.setVisibility(entry.isPinned() ? View.VISIBLE : View.GONE);

        applyStyle(holder);
        bindPreview(holder, entry);
    }

    /** A link's fetched preview (thumbnail, title over address), otherwise the link/text icon and the clip. */
    private void bindPreview(ClipboardViewHolder holder, ClipEntry entry) {
        setImageSize(holder.clipImageView, entry.isImage() ? IMAGE_SIZE_DP : ICON_SIZE_DP);
        if (entry.isImage()) {
            Bitmap picture = this.thumbnails != null ? this.thumbnails.get(entry.getImageFile()) : null;
            if (picture != null) {
                showThumbnail(holder.clipImageView, picture);
            } else {
                showIcon(holder.clipImageView, R.drawable.ic_settings_clipboard_images);
            }
            if (entry.getId() == this.noticeId) {
                holder.dataTextView.setText(R.string.clipboard_image_not_accepted);
            } else {
                holder.dataTextView.setText(this.imageRowText);
            }
            return;
        }
        boolean masked = isMasked(entry);
        String link = masked ? null : ClipboardWebImageProvider.webUrlOrNull(entry.getText());
        String previewUrl = link != null ? ClipboardWebImageProvider.previewUrlForLink(link) : null;
        OpenGraphMetadata preview = null;
        if (previewUrl != null) {
            // Asked first so a result that is ready immediately is shown by this bind.
            this.imageProvider.request(entry.getId(), previewUrl);
            preview = this.imageProvider.previewFor(entry.getId());
        }

        Bitmap thumbnail = preview != null ? preview.getImage() : null;
        if (thumbnail != null) {
            showThumbnail(holder.clipImageView, thumbnail);
        } else {
            showIcon(holder.clipImageView, link != null
                    ? R.drawable.ic_inputboard_clipboard_link
                    : R.drawable.ic_inputboard_clipboard_text);
        }

        if (preview != null && preview.getTitle() != null) {
            holder.dataTextView.setText(preview.getTitle() + "\n" + preview.getUrl());
        } else {
            holder.dataTextView.setText(masked
                    ? this.passwordKeeperMaskText
                    : shownText(entry.getText(), this.expandedIds.contains(entry.getId())));
        }
    }

    private static void setImageSize(ImageView image, int sizeDp) {
        int size = Math.round(sizeDp * image.getResources().getDisplayMetrics().density);
        ViewGroup.LayoutParams params = image.getLayoutParams();
        if (params.width != size) {
            params.width = size;
            params.height = size;
            image.setLayoutParams(params);
        }
    }

    private void showThumbnail(ImageView image, Bitmap bitmap) {
        image.setPadding(0, 0, 0, 0);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setImageTintList(null);
        image.setImageBitmap(bitmap);
    }

    private void showIcon(ImageView image, int drawable) {
        int pad = Math.round(8 * image.getResources().getDisplayMetrics().density);
        image.setPadding(pad, pad, pad, pad);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setImageResource(drawable);
        if (KeyboardColorManager.INSTANCE.isInitialized()) {
            KeyboardColorManager.INSTANCE.tint(image);
        }
    }

    /** The modern card or the legacy flat row, from the keyboard palette. */
    private void applyStyle(ClipboardViewHolder holder) {
        if (!KeyboardColorManager.INSTANCE.isInitialized()) {
            return;
        }
        KeyboardColorManager colors = KeyboardColorManager.INSTANCE;
        boolean modernBoards = KeyboardColorManager.styleSpec().getModernBoards();
        float density = holder.itemView.getResources().getDisplayMetrics().density;
        if (modernBoards) {
            holder.cardBackground.setColor(colors.getKeyColorAlt());
            holder.cardBackground.setCornerRadius(12 * density);
            holder.foreground.setBackground(holder.cardBackground);
            holder.foreground.setForeground(KeyboardColorManager.pressedHighlight());
            holder.clipImageView.setOutlineProvider(holder.roundedThumbnailOutline);
            holder.clipImageView.setClipToOutline(true);
            holder.getBinding().dividerImage.setVisibility(View.GONE);
        } else {
            // Re-applied per bind so an in-place theme change leaves no stale colour; sized by
            // fill() because the ImageView measures from the drawable.
            holder.foreground.setBackgroundColor(colors.getBackgroundColor());
            holder.foreground.setForeground(null);
            holder.clipImageView.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
            holder.clipImageView.setClipToOutline(false);
            holder.getBinding().dividerImage.setVisibility(View.VISIBLE);
            holder.getBinding().dividerImage.setImageDrawable(KeyboardColorManager.fill(
                    colors.getIconColor(KeyboardColorManager.ALPHA_DISABLED),
                    Math.max(1, Math.round(density)), Math.round(40 * density)));
        }
        holder.overflowButton.setBackground(KeyboardColorManager.pressedHighlight());
        holder.dataTextView.setTextColor(colors.getTextColor());
        colors.tint(holder.overflowButton);
        colors.tint(holder.pinGlyph, modernBoards ? colors.getAccentColor() : colors.getIconColor());
    }

    /** Long-press and overflow both anchor the menu to the overflow button. */
    boolean showMenu(ClipboardViewHolder holder) {
        PopupMenu menu = buildMenu(holder);
        if (menu == null) {
            return false;
        }
        this.menuLauncher.show(menu);
        return true;
    }

    PopupMenu buildMenu(ClipboardViewHolder holder) {
        final ClipEntry entry = holder.boundEntry;
        if (entry == null) {
            return null;
        }
        boolean masked = isMasked(entry);
        boolean truncated = !this.expandedIds.contains(entry.getId()) && holder.isTextTruncated();
        return ClipboardEntryMenu.build(holder.overflowButton,
                ClipboardEntryMenu.actionsFor(entry, masked, truncated),
                action -> onMenuAction(entry, action));
    }

    void onMenuAction(ClipEntry entry, int action) {
        if (action == ClipboardEntryMenu.ACTION_SHOW_FULL_TEXT) {
            this.expandedIds.add(entry.getId());
            int position = positionOf(entry.getId());
            if (position != RecyclerView.NO_POSITION) {
                notifyItemChanged(position);
            }
            return;
        }
        ClipboardActionCallback callback = this.actionCallback;
        if (callback == null) {
            return;
        }
        switch (action) {
            case ClipboardEntryMenu.ACTION_PIN:
                callback.onPinClip(entry, true);
                break;
            case ClipboardEntryMenu.ACTION_UNPIN:
                callback.onPinClip(entry, false);
                break;
            case ClipboardEntryMenu.ACTION_COPY:
                callback.onCopyClip(entry);
                break;
            case ClipboardEntryMenu.ACTION_SHARE:
                callback.onShareClip(entry);
                break;
            case ClipboardEntryMenu.ACTION_DELETE:
                callback.onDeleteClip(entry);
                break;
            default:
                break;
        }
    }

    @Override
    public void onPreviewReady(long entryId) {
        RecyclerView list = this.attachedList;
        if (list != null && list.isComputingLayout()) {
            // Finished inside a bind: RecyclerView refuses notifications mid-layout, so post it.
            list.post(() -> onPreviewReady(entryId));
            return;
        }
        int position = positionOf(entryId);
        if (position != RecyclerView.NO_POSITION) {
            notifyItemChanged(position, PAYLOAD_PREVIEW);
        }
    }

    /** Says so on the row for a moment: Android suppresses toasts from an app without notification permission. */
    void showImageNotAccepted(long entryId) {
        setNotice(entryId);
        this.noticeHandler.removeCallbacks(this.clearNotice);
        this.noticeHandler.postDelayed(this.clearNotice, NOTICE_MS);
        RecyclerView list = this.attachedList;
        if (list != null) {
            list.announceForAccessibility(list.getContext().getString(R.string.clipboard_image_not_accepted));
        }
    }

    private void setNotice(long entryId) {
        long previous = this.noticeId;
        this.noticeId = entryId;
        onPreviewReady(previous);
        if (entryId != previous) {
            onPreviewReady(entryId);
        }
    }

    /** The same image is never on two rows, so the first match is the only one. */
    private void onThumbnailReady(String name) {
        for (ClipboardItem item : getCurrentList()) {
            if (item.entry != null && name.equals(item.entry.getImageFile())) {
                onPreviewReady(item.entry.getId());
                return;
            }
        }
    }

    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onAttachedToRecyclerView(recyclerView);
        this.attachedList = recyclerView;
    }

    @Override
    public void onDetachedFromRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onDetachedFromRecyclerView(recyclerView);
        if (this.attachedList == recyclerView) {
            this.attachedList = null;
        }
    }

    private int positionOf(long stableId) {
        List<ClipboardItem> items = getCurrentList();
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).getStableId() == stableId) {
                return i;
            }
        }
        return RecyclerView.NO_POSITION;
    }

    static final class HeaderViewHolder extends RecyclerView.ViewHolder {

        private final TextView title;

        HeaderViewHolder(View view) {
            super(view);
            this.title = (TextView) view;
            ViewCompat.setAccessibilityHeading(view, true);
        }

        void bind(int titleRes) {
            this.title.setText(titleRes);
            if (KeyboardColorManager.INSTANCE.isInitialized()) {
                KeyboardColorManager colors = KeyboardColorManager.INSTANCE;
                boolean modernBoards = KeyboardColorManager.styleSpec().getModernBoards();
                this.title.setTextColor(modernBoards
                        ? colors.getAccentColor()
                        : colors.getHintColor(KeyboardColorManager.ALPHA_FULL));
                this.title.setTypeface(KeyboardView.mediumWeightTypeface(this.title.getTypeface()));
            }
        }
    }
}
