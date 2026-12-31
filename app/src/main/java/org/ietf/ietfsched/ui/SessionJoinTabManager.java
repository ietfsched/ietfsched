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

import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import androidx.fragment.app.Fragment;
import org.ietf.ietfsched.R;
import org.ietf.ietfsched.util.GeckoViewHelper;
import org.mozilla.geckoview.GeckoView;

/**
 * Manages the Join tab GeckoView for SessionDetailFragment.
 * Displays Meetecho Lite URL for on-site meeting participation.
 */
public class SessionJoinTabManager extends BaseGeckoViewTabManager {
    private static final String TAG = "SessionJoinTabManager";
    private static final String TAB_JOIN = "join";

    public SessionJoinTabManager(Fragment fragment, ViewGroup rootView, android.widget.TabHost tabHost,
            java.util.Map<String, GeckoViewHelper> geckoViewHelpers,
            java.util.Map<String, String> geckoViewTabUrls,
            java.util.Map<String, String> geckoViewInitialUrls) {
        super(fragment, rootView, tabHost, geckoViewHelpers, geckoViewTabUrls, geckoViewInitialUrls,
                TAB_JOIN, true); // Join tab is deep - navigation stays within GeckoView
        // Meetecho Datatracker login uses window.open + window.opener token handoff.
        // Do not reload Meetecho after OAuth ? that wipes the in-memory handoff.
        mGeckoViewHelper.setOAuthPopupsEnabled(true);
    }

    /**
     * Join uses dedicated lab-style TextureView siblings in {@code tab_session_join}, not the
     * shared Notes SurfaceView.
     */
    public void initializeGeckoView(GeckoView unusedSharedGeckoView) {
        initializeDedicatedJoinGeckoViews();
    }

    public void initializeDedicatedJoinGeckoViews() {
        if (mRootView == null) {
            Log.w(TAG, "initializeDedicatedJoinGeckoViews: mRootView is null");
            return;
        }
        GeckoView main = mRootView.findViewById(R.id.join_gecko_main);
        GeckoView popup = mRootView.findViewById(R.id.join_gecko_oauth_popup);
        if (main == null || popup == null) {
            Log.e(TAG, "initializeDedicatedJoinGeckoViews: join_gecko_main/popup missing from layout");
            return;
        }
        // TextureView siblings, fixed in layout — never reparented.
        main.setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW);
        popup.setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW);
        mGeckoViewHelper.setOAuthPopupGeckoView(popup);
        mGeckoViewHelper.initialize(main);
        Log.d(TAG, "initializeDedicatedJoinGeckoViews: main+popup TextureView ready");
    }

    public void updateJoinTab(String titleString, GeckoView sharedGeckoView) {
        updateJoinTab(titleString, sharedGeckoView, null);
    }

    public void updateJoinTab(String titleString, GeckoView sharedGeckoView, String onsiteUrl) {
        Log.d(TAG, "updateJoinTab: titleString=" + titleString + ", onsiteUrl=" + onsiteUrl
                + ", mRootView=" + (mRootView != null));
        if (titleString == null && (onsiteUrl == null || onsiteUrl.isEmpty())) {
            Log.w(TAG, "updateJoinTab: titleString is null, showing loading message");
            initializeDedicatedJoinGeckoViews();
            loadLoadingMessage(null, R.id.tab_session_join,
                    "Join information is being downloaded. Please check back in a moment or use the Refresh button.");
            return;
        }

        if (mRootView == null) {
            Log.w(TAG, "updateJoinTab: mRootView is null, returning");
            return;
        }

        boolean joinTabActive = mTabHost != null && TAB_JOIN.equals(mTabHost.getCurrentTabTag());
        final String meetechoUrl = resolveJoinUrl(titleString, onsiteUrl);
        Log.d(TAG, "updateJoinTab: Join URL='" + meetechoUrl + "' from title='" + titleString + "'");

        if (meetechoUrl != null && !meetechoUrl.isEmpty()) {

            String lastUrl = mGeckoViewTabUrls.get(TAB_JOIN);
            if (!meetechoUrl.equals(lastUrl)) {
                Log.d(TAG, "updateJoinTab: URL changed, joinTabActive=" + joinTabActive);
                mGeckoViewTabUrls.put(TAB_JOIN, meetechoUrl);
                if (mGeckoViewInitialUrls.get(TAB_JOIN) == null) {
                    mGeckoViewInitialUrls.put(TAB_JOIN, meetechoUrl);
                }
            } else {
                Log.d(TAG, "updateJoinTab: URL unchanged: " + meetechoUrl);
            }

            if (!joinTabActive) {
                Log.d(TAG, "updateJoinTab: Skipping init/load - Join tab not active");
                return;
            }

            initializeDedicatedJoinGeckoViews();

            if (mGeckoViewHelper.getGeckoView() == null || mGeckoViewHelper.getGeckoSession() == null) {
                Log.w(TAG, "updateJoinTab: GeckoView not initialized");
                return;
            }

            if (mGeckoViewHelper.isOAuthPopupOpen()) {
                Log.d(TAG, "updateJoinTab: OAuth in progress, preserving popup");
                return;
            }

            if (!meetechoUrl.equals(lastUrl)) {
                Log.d(TAG, "updateJoinTab: Loading URL: " + meetechoUrl);
                mGeckoViewHelper.loadUrl(meetechoUrl);
            } else if (!mGeckoViewHelper.hasMainSessionContent()) {
                Log.d(TAG, "updateJoinTab: Loading initial URL: " + meetechoUrl);
                mGeckoViewHelper.loadUrl(meetechoUrl);
            } else {
                Log.d(TAG, "updateJoinTab: Preserving loaded session at " + mGeckoViewHelper.getCurrentUrl());
            }
        } else {
            Log.w(TAG, "updateJoinTab: no Join URL for this session");
            mGeckoViewTabUrls.remove(TAB_JOIN);
            mGeckoViewInitialUrls.remove(TAB_JOIN);
            if (joinTabActive) {
                initializeDedicatedJoinGeckoViews();
                loadLoadingMessage(null, R.id.tab_session_join,
                        "Join information is being downloaded. Please check back in a moment or use the Refresh button.");
            }
        }
    }

    public void updateJoinTab(String titleString) {
        updateJoinTab(titleString, null, null);
    }

    /**
     * Prefer the official onsite URL ({@code ?session=}). Fall back to the
     * acronym URL when the stored link is missing.
     */
    private String resolveJoinUrl(String titleString, String onsiteUrl) {
        if (onsiteUrl != null) {
            String trimmed = onsiteUrl.trim();
            if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                return trimmed;
            }
        }
        String groupAcronym = extractGroupAcronym(titleString);
        if (groupAcronym == null || groupAcronym.isEmpty()) {
            return null;
        }
        int meetingNumber = org.ietf.ietfsched.util.MeetingPreferences.getCurrentMeetingNumber(
                mFragment.getActivity());
        return "https://meetings.conf.meetecho.com/onsite" + meetingNumber + "/?group=" + groupAcronym;
    }

    private String extractGroupAcronym(String titleString) {
        if (titleString == null || !titleString.contains(" - ")) {
            return null;
        }

        String[] parts = titleString.split(" - ", 3);
        Log.d(TAG, "updateJoinTab: Split title into " + parts.length + " parts");

        if (parts.length >= 2) {
            String groupAcronym = parts[1].toLowerCase(java.util.Locale.ROOT).trim();
            if (groupAcronym.startsWith("-")) {
                groupAcronym = groupAcronym.substring(1).trim();
            }
            return groupAcronym;
        } else if (parts.length == 1 && titleString.startsWith(" -")) {
            String[] altParts = titleString.split(" -", 3);
            if (altParts.length >= 2) {
                return altParts[1].split(" -", 2)[0].toLowerCase(java.util.Locale.ROOT).trim();
            }
        }
        return null;
    }

    @Override
    protected String getErrorMessage() {
        return mFragment.getString(R.string.join_error_message);
    }
}
