package com.nokoding.visorlink;

/**
 * The Spotify client id built into the app: none. Each person makes their own app in Spotify's developer dashboard and
 * pastes its client id on the SPOTIFY screen, because Spotify lets an app in development mode sign in five people at most,
 * each added by hand. There is no client secret.
 */
final class SpotApp {
    private SpotApp() {}

    static final String CLIENT_ID = "";

    /** The id to sign in with: the pasted one. "" when there is none or the text is not an id. */
    static String pick(String typed) {
        String t = typed == null ? "" : typed.trim();
        return t.isEmpty() ? CLIENT_ID : SpotPkce.clientId(t);
    }
}
