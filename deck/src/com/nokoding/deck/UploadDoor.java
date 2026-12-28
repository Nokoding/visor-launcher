package com.nokoding.deck;

import android.content.Context;

import java.io.InputStream;

/**
 * 2.50: a route of the receiver that takes a file and that the public build leaves out. NoteServer only knows this
 * interface. The class behind it (ZipServe) is found by name (UploadDoors).
 */
interface UploadDoor {
    boolean takes(String path);

    /** The sender's address, rate and token are already checked. */
    PackRoutes.Reply take(Context c, NoteHttp.Head head, InputStream body);

    /** 2.66: the packs made from zips, for GET /packs and its zip routes. */
    PackRoutes.Shelf shelf(Context c, PackApply.KV kv, Runnable changed);
}
