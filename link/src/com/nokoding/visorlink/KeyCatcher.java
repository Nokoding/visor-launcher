package com.nokoding.visorlink;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.CorrectionInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;

import java.util.ArrayList;
import java.util.List;

/**
 * 1.12: what the phone's keyboard types into. It shows nothing and keeps nothing: every change goes to the TV at once. It asks
 * for no suggestions and no personal learning. Composing words, delete and enter of any phone keyboard become backspaces, text
 * and keys (TypedText, CtlKeys). Nothing here is stored or logged.
 */
final class KeyCatcher extends View {
    interface Out {
        void send(List<byte[]> messages);
        /** Characters that the TV could not take. */
        void leftOut(int n);
    }

    private final TypedText typed = new TypedText();
    private final Out out;
    boolean canPaste = true;
    /** 1.17 the layout for the TV's text field, one of AutoKeyboard's kinds. */
    private int kind;

    KeyCatcher(Context c, Out out) {
        super(c);
        this.out = out;
        setFocusable(true);
        setFocusableInTouchMode(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setSaveEnabled(false);
    }

    /** A new keyboard session: nothing from before can be edited. */
    void open(int forKind) {
        kind = forKind;
        typed.clear();
        requestFocus();
        InputMethodManager m = manager();
        if (m == null) return;
        m.restartInput(this);
        m.showSoftInput(this, 0);
    }

    void close() {
        InputMethodManager m = manager();
        if (m != null) m.hideSoftInputFromWindow(getWindowToken(), 0);
        typed.clear();
        clearFocus();
    }

    private InputMethodManager manager() { return (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE); }

    private void edit(TypedText.Edit e) {
        List<byte[]> all = CtlKeys.edit(e, canPaste);
        if (!all.isEmpty()) out.send(all);
        if (!canPaste) {
            int lost = CtlKeys.type(e.type, false, new ArrayList<byte[]>());
            if (lost > 0) out.leftOut(lost);
        }
        if (e.type.indexOf('\n') >= 0) typed.clear();
    }

    private void key(int usage) {
        ArrayList<byte[]> all = new ArrayList<>();
        CtlKeys.tap(usage, all);
        out.send(all);
        typed.clear();
    }

    @Override
    public boolean onCheckIsTextEditor() { return true; }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo info) {
        info.inputType = layout(kind);
        int action = kind == AutoKeyboard.SEARCH ? EditorInfo.IME_ACTION_SEARCH : kind == AutoKeyboard.ADDRESS ? EditorInfo.IME_ACTION_GO
                : EditorInfo.IME_ACTION_NONE | EditorInfo.IME_FLAG_NO_ENTER_ACTION;
        info.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | EditorInfo.IME_FLAG_NO_FULLSCREEN | action;
        info.initialSelStart = info.initialSelEnd = typed.length();
        return new BaseInputConnection(this, false) {
            @Override public boolean commitText(CharSequence text, int cursor) {
                edit(typed.commit(text.toString()));
                return true;
            }

            @Override public boolean setComposingText(CharSequence text, int cursor) {
                edit(typed.compose(text.toString()));
                return true;
            }

            @Override public boolean finishComposingText() {
                typed.finish();
                return true;
            }

            @Override public boolean setComposingRegion(int start, int end) {
                typed.region(start, end);
                return true;
            }

            @Override public boolean commitCorrection(CorrectionInfo info) { return true; }

            @Override public boolean deleteSurroundingText(int before, int after) {
                edit(typed.delete(before, after, false));
                return true;
            }

            @Override public boolean deleteSurroundingTextInCodePoints(int before, int after) {
                edit(typed.delete(before, after, true));
                return true;
            }

            @Override public boolean setSelection(int start, int end) { return true; }

            @Override public CharSequence getTextBeforeCursor(int n, int flags) { return typed.before(n); }

            @Override public CharSequence getTextAfterCursor(int n, int flags) { return ""; }

            @Override public CharSequence getSelectedText(int flags) { return null; }

            @Override public ExtractedText getExtractedText(ExtractedTextRequest request, int flags) { return null; }

            @Override public int getCursorCapsMode(int modes) { return 0; }

            @Override public boolean performEditorAction(int action) {
                key(CtlMsg.ENTER);
                return true;
            }

            @Override public boolean performContextMenuAction(int id) {
                if (id == android.R.id.paste || id == android.R.id.pasteAsPlainText) paste();
                return true;
            }

            @Override public boolean sendKeyEvent(KeyEvent e) {
                if (e.getAction() == KeyEvent.ACTION_DOWN) hardKey(e);
                return true;
            }
        };
    }

    private static int layout(int kind) {
        switch (kind) {
            case AutoKeyboard.NUMBER:
                return InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED;
            case AutoKeyboard.ADDRESS:
                return InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
            case AutoKeyboard.SEARCH:
                return InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
            case AutoKeyboard.PASSWORD:
                return InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
            default:
                // the visible password kind is what keeps most keyboards from suggesting
                return InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        }
    }

    private void paste() {
        ClipboardManager m = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData clip = m == null ? null : m.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) return;
        CharSequence s = clip.getItemAt(0).coerceToText(getContext());
        if (s != null) edit(typed.commit(s.toString()));
    }

    /** A key event from the phone keyboard or a real one. False when it is not for the TV. */
    private boolean hardKey(KeyEvent e) {
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_DEL: edit(typed.delete(1, 0, true)); return true;
            case KeyEvent.KEYCODE_FORWARD_DEL: edit(typed.delete(0, 1, true)); return true;
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER: key(CtlMsg.ENTER); return true;
            case KeyEvent.KEYCODE_TAB: key(CtlMsg.TAB); return true;
            case KeyEvent.KEYCODE_ESCAPE: key(CtlMsg.ESCAPE); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT: key(CtlMsg.ARROW_LEFT); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: key(CtlMsg.ARROW_RIGHT); return true;
            case KeyEvent.KEYCODE_DPAD_UP: key(CtlMsg.ARROW_UP); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: key(CtlMsg.ARROW_DOWN); return true;
            default: {
                int c = e.getUnicodeChar();
                if (c <= 0 || (c & android.view.KeyCharacterMap.COMBINING_ACCENT) != 0) return false;
                edit(typed.commit(new String(Character.toChars(c))));
                return true;
            }
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        return keyCode != KeyEvent.KEYCODE_BACK && hardKey(event) || super.onKeyDown(keyCode, event);
    }
}
