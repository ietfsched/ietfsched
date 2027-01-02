/*
 * Copyright 2025
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.ietf.ietfsched.ui;

import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import androidx.fragment.app.Fragment;
import org.ietf.ietfsched.io.RemoteExecutor;
import org.ietf.ietfsched.provider.ScheduleContract;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Handles fetching slides and Internet drafts for sessions.
 * agenda-data does not include either list, so both are loaded from the
 * session detail API when the Content tab opens.
 */
public class SessionDraftFetcher {
    private static final String TAG = "SessionDraftFetcher";
    private static final Pattern SLIDE_MEETING = Pattern.compile("^slides-(\\d+)-");
    
    private final Fragment mFragment;
    private final Uri mSessionUri;
    private final RemoteExecutor mRemoteExecutor;
    private final Runnable mOnDraftsFetchedCallback;
    private boolean mFetchInFlight = false;
    
    public SessionDraftFetcher(Fragment fragment, Uri sessionUri, RemoteExecutor remoteExecutor, 
            Runnable onDraftsFetchedCallback) {
        mFragment = fragment;
        mSessionUri = sessionUri;
        mRemoteExecutor = remoteExecutor;
        mOnDraftsFetchedCallback = onDraftsFetchedCallback;
    }
    
    /**
     * True when {@code pdfUrl} contains at least one stored slide entry.
     * The importer writes {@code ::} when agenda-data has no presentations.
     */
    public static boolean hasStoredSlides(String pdfUrl) {
        if (TextUtils.isEmpty(pdfUrl)) {
            return false;
        }
        for (String entry : pdfUrl.split("::")) {
            if (!entry.trim().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Fetches slides and drafts on-demand when Content tab is opened.
     * This runs in the background and updates the database if successful.
     */
    public void fetchDraftsOnDemand() {
        if (mFetchInFlight || mFragment.getActivity() == null) {
            return;
        }

        // Check what is already stored, and get session_res_uri
        Cursor cursor = null;
        String sessionResUri = null;
        boolean haveSlides = false;
        boolean haveDrafts = false;
        try {
            cursor = mFragment.getActivity().getContentResolver().query(
                mSessionUri,
                new String[]{
                    ScheduleContract.Sessions.SESSION_PDF_URL,
                    ScheduleContract.Sessions.SESSION_DRAFTS_URL,
                    ScheduleContract.Sessions.SESSION_RES_URI
                },
                null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                haveSlides = hasStoredSlides(cursor.getString(0));
                haveDrafts = !TextUtils.isEmpty(cursor.getString(1));
                sessionResUri = cursor.getString(2);
                if (haveSlides && haveDrafts) {
                    return;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "fetchDraftsOnDemand: Error checking database", e);
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }

        // If no session_res_uri, can't fetch materials
        if (TextUtils.isEmpty(sessionResUri)) {
            return;
        }

        mFetchInFlight = true;
        final String finalSessionResUri = sessionResUri;
        final boolean fetchSlides = !haveSlides;
        final boolean fetchDrafts = !haveDrafts;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String detailUrl = "https://datatracker.ietf.org" + finalSessionResUri + "?format=json";
                    JSONObject detailJson = mRemoteExecutor.executeJSONGet(detailUrl);
                    if (detailJson == null) {
                        return;
                    }
                    JSONArray materialsArray = detailJson.optJSONArray("materials");
                    if (materialsArray == null || materialsArray.length() == 0) {
                        return;
                    }

                    ContentValues values = new ContentValues();
                    if (fetchDrafts) {
                        List<String> draftList = parseDraftsFromMaterials(materialsArray);
                        if (draftList != null && draftList.size() > 0) {
                            values.put(ScheduleContract.Sessions.SESSION_DRAFTS_URL, TextUtils.join("::", draftList));
                        }
                    }
                    if (fetchSlides) {
                        List<String> slideList = loadSlides(finalSessionResUri, materialsArray);
                        if (slideList != null && slideList.size() > 0) {
                            values.put(ScheduleContract.Sessions.SESSION_PDF_URL, TextUtils.join("::", slideList));
                        }
                    }
                    if (values.size() == 0 || mFragment.getActivity() == null) {
                        return;
                    }
                    mFragment.getActivity().getContentResolver().update(mSessionUri, values, null, null);
                    if (mOnDraftsFetchedCallback != null) {
                        new Handler(Looper.getMainLooper()).post(mOnDraftsFetchedCallback);
                    }
                } catch (Exception e) {
                    Log.w(TAG, "fetchDraftsOnDemand: Failed to fetch session materials", e);
                } finally {
                    mFetchInFlight = false;
                }
            }
        }).start();
    }

    /**
     * Build {@code title|||url} slide entries from session materials.
     * Titles come from the document API; order comes from sessionpresentation when available.
     */
    private List<String> loadSlides(String sessionResUri, JSONArray materialsArray) throws Exception {
        List<String> slideNames = parseSlideNamesFromMaterials(materialsArray);
        if (slideNames.isEmpty()) {
            return slideNames;
        }

        Map<String, Integer> orderByName = fetchSlideOrder(sessionResUri);
        if (!orderByName.isEmpty()) {
            Collections.sort(slideNames, new Comparator<String>() {
                @Override
                public int compare(String left, String right) {
                    int leftOrder = orderByName.containsKey(left) ? orderByName.get(left) : Integer.MAX_VALUE;
                    int rightOrder = orderByName.containsKey(right) ? orderByName.get(right) : Integer.MAX_VALUE;
                    if (leftOrder != rightOrder) {
                        return leftOrder - rightOrder;
                    }
                    return left.compareTo(right);
                }
            });
        }

        Map<String, String> titles = fetchSlideTitles(slideNames);
        List<String> slides = new ArrayList<>();
        for (String name : slideNames) {
            String title = titles.get(name);
            if (TextUtils.isEmpty(title)) {
                title = name;
            }
            slides.add(title + "|||" + slideUrl(name));
        }
        return slides;
    }

    private Map<String, Integer> fetchSlideOrder(String sessionResUri) {
        Map<String, Integer> orderByName = new HashMap<>();
        try {
            String sessionId = sessionIdFromResUri(sessionResUri);
            if (TextUtils.isEmpty(sessionId)) {
                return orderByName;
            }
            String url = "https://datatracker.ietf.org/api/v1/meeting/sessionpresentation/?session="
                    + sessionId + "&limit=100&format=json";
            JSONObject json = mRemoteExecutor.executeJSONGet(url);
            JSONArray objects = json != null ? json.optJSONArray("objects") : null;
            if (objects == null) {
                return orderByName;
            }
            for (int i = 0; i < objects.length(); i++) {
                JSONObject item = objects.getJSONObject(i);
                String name = documentNameFromUri(item.optString("document", ""));
                if (name != null && name.startsWith("slides-")) {
                    orderByName.put(name, item.optInt("order", i + 1));
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "fetchSlideOrder: Failed to load presentation order", e);
        }
        return orderByName;
    }

    private Map<String, String> fetchSlideTitles(List<String> slideNames) {
        Map<String, String> titles = new LinkedHashMap<>();
        if (slideNames == null || slideNames.isEmpty()) {
            return titles;
        }
        try {
            StringBuilder joined = new StringBuilder();
            for (int i = 0; i < slideNames.size(); i++) {
                if (i > 0) {
                    joined.append(',');
                }
                joined.append(URLEncoder.encode(slideNames.get(i), StandardCharsets.UTF_8.name()));
            }
            String url = "https://datatracker.ietf.org/api/v1/doc/document/?name__in="
                    + joined
                    + "&limit=100&format=json";
            JSONObject json = mRemoteExecutor.executeJSONGet(url);
            JSONArray objects = json != null ? json.optJSONArray("objects") : null;
            if (objects == null) {
                return titles;
            }
            for (int i = 0; i < objects.length(); i++) {
                JSONObject item = objects.getJSONObject(i);
                String name = item.optString("name", "");
                String title = item.optString("title", "");
                if (!name.isEmpty() && !title.isEmpty()) {
                    titles.put(name, title);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "fetchSlideTitles: Failed to load slide titles", e);
        }
        return titles;
    }

    static List<String> parseSlideNamesFromMaterials(JSONArray materialsArray) {
        List<String> names = new ArrayList<>();
        if (materialsArray == null) {
            return names;
        }
        try {
            for (int i = 0; i < materialsArray.length(); i++) {
                String name = documentNameFromUri(materialsArray.getString(i));
                if (name != null && name.startsWith("slides-") && !names.contains(name)) {
                    names.add(name);
                }
            }
        } catch (JSONException e) {
            Log.w(TAG, "Error parsing materials for slides", e);
        }
        return names;
    }

    static String slideUrl(String name) {
        Matcher matcher = SLIDE_MEETING.matcher(name);
        if (matcher.find()) {
            return "https://datatracker.ietf.org/meeting/" + matcher.group(1) + "/materials/" + name;
        }
        return "https://datatracker.ietf.org/doc/" + name + "/";
    }

    private static String sessionIdFromResUri(String sessionResUri) {
        if (sessionResUri == null) {
            return null;
        }
        String[] parts = sessionResUri.split("/");
        for (int i = parts.length - 1; i >= 0; i--) {
            if (!parts[i].isEmpty()) {
                return parts[i];
            }
        }
        return null;
    }

    private static String documentNameFromUri(String materialUri) {
        if (materialUri == null || !materialUri.contains("/document/")) {
            return null;
        }
        String[] parts = materialUri.split("/");
        for (String part : parts) {
            if (part.startsWith("slides-") || part.startsWith("draft-") || part.startsWith("agenda-")) {
                return part;
            }
        }
        // Fall back to the last non-empty path segment.
        for (int i = parts.length - 1; i >= 0; i--) {
            if (!parts[i].isEmpty()) {
                return parts[i];
            }
        }
        return null;
    }
    
    /**
     * Parse Internet drafts from a materials JSONArray.
     * Returns a list of draft entries in "draft-name|||url" format, where draft-name is the raw draft identifier (e.g., "draft-ietf-6man-enhanced-vpn-vtn-id").
     */
    public static java.util.List<String> parseDraftsFromMaterials(JSONArray materialsArray) {
        java.util.List<String> draftList = new java.util.ArrayList<>();
        if (materialsArray == null) return draftList;
        
        try {
            for (int i = 0; i < materialsArray.length(); i++) {
                String materialUri = materialsArray.getString(i);
                // Materials are API endpoints like "/api/v1/doc/document/draft-richardson-emu-eap-onboarding/"
                if (materialUri != null && materialUri.contains("/api/") && materialUri.contains("draft-")) {
                    // Extract draft name from URI: /api/v1/doc/document/draft-name/ -> draft-name
                    String[] parts = materialUri.split("/");
                    for (String part : parts) {
                        if (part.startsWith("draft-")) {
                            // Construct URL to the draft document
                            String draftUrl = "https://datatracker.ietf.org/doc/" + part + "/";
                            // Use draft name as-is (e.g., "draft-ietf-6man-enhanced-vpn-vtn-id")
                            draftList.add(part + "|||" + draftUrl);
                            break;
                        }
                    }
                }
            }
        } catch (JSONException e) {
            Log.w(TAG, "Error parsing materials for drafts", e);
        }
        return draftList;
    }
    
    /**
     * Reset the fetched flag (useful for testing or when session changes).
     */
    public void reset() {
        mFetchInFlight = false;
    }
}
