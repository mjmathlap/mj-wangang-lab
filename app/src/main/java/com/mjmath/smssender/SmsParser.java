package com.mjmath.smssender;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
* Parses a text block into recipients.
*
* Supported formats:
* 1) Block format, blocks separated by a line of "===" (3 or more '='):
*      ===
*      홍길동 어머님
*      01000000000
*      메시지 본문 (여러 줄 가능)
*      ===
* 2) JSON array (when the input starts with '['):
*      [{"name":"...","phone":"...","body":"..."}]
*/
final class SmsParser {

private SmsParser() {
}

static List<Recipient> parse(String raw) {
List<Recipient> result = new ArrayList<>();
if (raw == null) {
return result;
}
String text = raw.replace("\r\n", "\n").replace('\r', '\n').trim();
if (text.isEmpty()) {
return result;
}

// Format 2: JSON array
if (text.startsWith("[")) {
try {
JSONArray array = new JSONArray(text);
for (int i = 0; i < array.length(); i++) {
JSONObject o = array.optJSONObject(i);
if (o == null) {
continue;
}
String name = safeString(o, "name");
String phone = safeString(o, "phone");
String body = safeString(o, "body");
if (body.isEmpty()) {
body = safeString(o, "message");
}
if (body.isEmpty()) {
body = safeString(o, "text");
}
Recipient r = build(name, phone, body);
if (r != null) {
result.add(r);
}
}
if (!result.isEmpty()) {
return result;
}
} catch (Exception ignored) {
// Not valid JSON: fall through to the block format.
}
}

// Format 1: block format
String[] lines = text.split("\n", -1);
List<String> block = new ArrayList<>();
for (int i = 0; i <= lines.length; i++) {
boolean end = (i == lines.length);
String line = end ? "" : lines[i];
boolean separator = !end && line.trim().matches("={3,}");
if (end || separator) {
Recipient r = parseBlock(block);
if (r != null) {
result.add(r);
}
block.clear();
} else {
block.add(line);
}
}
return result;
}

private static String safeString(JSONObject o, String key) {
if (!o.has(key) || o.isNull(key)) {
return "";
}
return o.optString(key, "").trim();
}

private static Recipient parseBlock(List<String> rawLines) {
int start = 0;
int end = rawLines.size();
while (start < end && rawLines.get(start).trim().isEmpty()) {
start++;
}
while (end > start && rawLines.get(end - 1).trim().isEmpty()) {
end--;
}
if (end - start < 2) {
return null;
}

String name = rawLines.get(start).trim();
String phoneRaw = rawLines.get(start + 1).trim();
String digits = normalizePhone(phoneRaw);
if (digits == null) {
return null;
}

StringBuilder body = new StringBuilder();
for (int i = start + 2; i < end; i++) {
if (body.length() > 0) {
body.append('\n');
}
body.append(rawLines.get(i));
}
return new Recipient(name, digits, formatPhone(digits), body.toString());
}

private static Recipient build(String name, String phoneRaw, String body) {
String digits = normalizePhone(phoneRaw);
if (digits == null) {
return null;
}
String cleanName = (name == null ? "" : name).trim();
if (cleanName.isEmpty()) {
cleanName = formatPhone(digits);
}
return new Recipient(cleanName, digits, formatPhone(digits), body == null ? "" : body.trim());
}

/** Keeps digits only, converts +82 numbers to 0-prefixed form, returns null if it is not a phone number. */
static String normalizePhone(String raw) {
if (raw == null) {
return null;
}
StringBuilder sb = new StringBuilder();
for (int i = 0; i < raw.length(); i++) {
char c = raw.charAt(i);
if (c >= '0' && c <= '9') {
sb.append(c);
}
}
String d = sb.toString();
if (d.startsWith("82") && d.length() >= 12) {
d = "0" + d.substring(2);
}
if (d.length() < 9 || d.length() > 11) {
return null;
}
return d;
}

/** Formats digits as 010-1234-5678 (and similar Korean number shapes) for display only. */
static String formatPhone(String d) {
if (d == null) {
return "";
}
if (d.length() == 11) {
return d.substring(0, 3) + "-" + d.substring(3, 7) + "-" + d.substring(7);
}
if (d.length() == 10) {
if (d.startsWith("02")) {
return "02-" + d.substring(2, 6) + "-" + d.substring(6);
}
return d.substring(0, 3) + "-" + d.substring(3, 6) + "-" + d.substring(6);
}
if (d.length() == 9) {
if (d.startsWith("02")) {
return "02-" + d.substring(2, 5) + "-" + d.substring(5);
}
return d.substring(0, 2) + "-" + d.substring(2, 5) + "-" + d.substring(5);
}
return d;
}
}
