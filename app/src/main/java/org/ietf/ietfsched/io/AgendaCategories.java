/*
 * Copyright 2026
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

package org.ietf.ietfsched.io;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Area, group, and BoF classification from agenda-data {@code categories}.
 * The tree is a list of filter groups. Working-group areas are the first lists;
 * later lists include type buckets such as Coding, plus extra sessions whose
 * {@code toggled_by} names the real area.
 */
class AgendaCategories {
	private static final class GroupInfo {
		final String area;
		final boolean isBof;
		final int areaScore;

		GroupInfo(String area, boolean isBof, int areaScore) {
			this.area = area;
			this.isBof = isBof;
			this.areaScore = areaScore;
		}
	}

	private final Map<String, GroupInfo> mGroups = new HashMap<>();
	private final Set<String> mAreaKeywords = new HashSet<>();

	static AgendaCategories parse(JSONArray categories) {
		AgendaCategories parsed = new AgendaCategories();
		if (categories == null) {
			return parsed;
		}
		// First pass: collect area keywords from the area and organization lists.
		for (int i = 0; i < categories.length(); i++) {
			JSONArray group = categories.optJSONArray(i);
			if (group == null) {
				continue;
			}
			boolean areaList = i < 2;
			for (int j = 0; j < group.length(); j++) {
				JSONObject node = group.optJSONObject(j);
				if (node == null) {
					continue;
				}
				String keyword = keywordOf(node);
				if (areaList && keyword != null) {
					parsed.mAreaKeywords.add(keyword);
				}
			}
		}
		for (int i = 0; i < categories.length(); i++) {
			JSONArray group = categories.optJSONArray(i);
			if (group == null) {
				continue;
			}
			for (int j = 0; j < group.length(); j++) {
				JSONObject node = group.optJSONObject(j);
				if (node != null) {
					parsed.walk(node, null);
				}
			}
		}
		return parsed;
	}

	void apply(Meeting meeting) {
		if (meeting == null || meeting.group == null) {
			return;
		}
		GroupInfo info = mGroups.get(meeting.group.toLowerCase(Locale.ROOT));
		if (info == null) {
			return;
		}
		if (info.area != null && !info.area.isEmpty()
				&& !info.area.equalsIgnoreCase(meeting.group)) {
			meeting.area = info.area;
		}
		meeting.isBof = info.isBof;
	}

	private void walk(JSONObject node, String parentKeyword) {
		String keyword = keywordOf(node);
		JSONArray children = node.optJSONArray("children");
		boolean hasChildren = children != null && children.length() > 0;
		if (keyword != null) {
			String area = areaFor(parentKeyword, node.optJSONArray("toggled_by"));
			boolean isBof = node.optBoolean("is_bof", false);
			if (parentKeyword != null || !hasChildren || isBof) {
				put(keyword, area, isBof);
			} else if (mAreaKeywords.contains(keyword)) {
				// Top-level area or organization with children, such as ART or IRTF.
			} else if (area != null) {
				put(keyword, area, isBof);
			}
		}
		if (!hasChildren) {
			return;
		}
		String childParent = keyword != null ? keyword : parentKeyword;
		for (int i = 0; i < children.length(); i++) {
			JSONObject child = children.optJSONObject(i);
			if (child != null) {
				walk(child, childParent);
			}
		}
	}

	private void put(String keyword, String area, boolean isBof) {
		int score = areaScore(area);
		GroupInfo existing = mGroups.get(keyword);
		if (existing != null) {
			if (existing.isBof && !isBof) {
				return;
			}
			if (existing.isBof == isBof && existing.areaScore >= score) {
				return;
			}
		}
		mGroups.put(keyword, new GroupInfo(area, isBof, score));
	}

	private String areaFor(String parentKeyword, JSONArray toggledBy) {
		if (parentKeyword != null && areaScore(parentKeyword) >= 2) {
			return parentKeyword;
		}
		String fromToggle = firstAreaToggle(toggledBy);
		if (fromToggle != null) {
			return fromToggle;
		}
		if (parentKeyword != null && !"bof".equals(parentKeyword)) {
			return parentKeyword;
		}
		return fromToggle;
	}

	private String firstAreaToggle(JSONArray toggledBy) {
		if (toggledBy == null) {
			return null;
		}
		String fallback = null;
		for (int i = 0; i < toggledBy.length(); i++) {
			String value = toggledBy.optString(i, "").trim().toLowerCase(Locale.ROOT);
			if (value.isEmpty() || "bof".equals(value)) {
				continue;
			}
			if (areaScore(value) >= 2) {
				return value;
			}
			if (fallback == null) {
				fallback = value;
			}
		}
		return fallback;
	}

	private int areaScore(String area) {
		if (area == null || area.isEmpty() || "bof".equals(area)) {
			return 0;
		}
		if (mAreaKeywords.contains(area)) {
			return 3;
		}
		if ("ietf".equals(area) || "ietfadminllc".equals(area) || "rfceditor".equals(area)) {
			return 2;
		}
		return 1;
	}

	private static String keywordOf(JSONObject node) {
		String keyword = node.optString("keyword", "").trim().toLowerCase(Locale.ROOT);
		if (keyword.isEmpty() || "null".equals(keyword)) {
			return null;
		}
		return keyword;
	}
}
