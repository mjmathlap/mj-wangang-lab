package com.mjmath.smssender;

import android.Manifest;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.telephony.SmsManager;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;

/**
* MJ 문자 발송기.
*
* No INTERNET permission, no ads, no analytics, no servers, no background sending.
* A message leaves the phone only when the user taps "선택한 N건 발송" and confirms the dialog.
*/
public class MainActivity extends AppCompatActivity {

private static final String ACTION_SMS_SENT = "com.mjmath.smssender.ACTION_SMS_SENT";
private static final String EXTRA_ITEM = "item";
private static final String EXTRA_PART = "part";

private static final String STATE_NAMES = "names";
private static final String STATE_PHONES = "phones";
private static final String STATE_BODIES = "bodies";

private final List<Recipient> items = new ArrayList<>();
private final List<Recipient> sendQueue = new ArrayList<>();
private final Handler handler = new Handler(Looper.getMainLooper());

private View rootView;
private View headerView;
private View bottomBarView;
private LinearLayout listContainer;
private View emptyState;
private TextView summaryText;
private MaterialButton pasteButton;
private MaterialButton clearButton;
private MaterialButton sendButton;

private boolean sending = false;
private boolean receiverRegistered = false;
private boolean pendingSendAfterPermission = false;

private int queuePos = 0;
private int currentIndex = -1;
private int currentTotalParts = 0;
private int currentPendingParts = 0;
private int currentFailedParts = 0;
private int currentFailureCode = Activity.RESULT_OK;
private int nextRequestCode = 2000;
private int sentOkCount = 0;
private int sentFailCount = 0;

private ActivityResultLauncher<String> smsPermissionLauncher;

private final BroadcastReceiver smsSentReceiver = new BroadcastReceiver() {
@Override
public void onReceive(Context context, Intent intent) {
if (!sending || intent == null) {
return;
}
int itemIndex = intent.getIntExtra(EXTRA_ITEM, -1);
if (itemIndex != currentIndex) {
return;
}
int code = getResultCode();
if (code == Activity.RESULT_OK) {
currentPendingParts--;
} else {
currentFailedParts++;
currentPendingParts--;
if (currentFailureCode == Activity.RESULT_OK) {
currentFailureCode = code;
}
}
if (currentPendingParts <= 0) {
currentPendingParts = 0;
finishCurrentItem();
}
}
};

@Override
protected void onCreate(Bundle savedInstanceState) {
super.onCreate(savedInstanceState);
WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
setContentView(R.layout.activity_main);

bindViews();
setupEdgeToEdge();
registerSmsReceiver();
setupPermissionLauncher();
setupListeners();

if (savedInstanceState != null) {
restoreItems(savedInstanceState);
} else {
handleShareIntent(getIntent());
}
refreshSummary();
}

@Override
protected void onNewIntent(Intent intent) {
super.onNewIntent(intent);
setIntent(intent);
if (intent != null && Intent.ACTION_SEND.equals(intent.getAction())) {
if (sending) {
toast("발송이 끝난 뒤에 다시 불러와 주세요.");
return;
}
handleShareIntent(intent);
}
}

@Override
  protected void onSaveInstanceState(@NonNull Bundle outState) {
super.onSaveInstanceState(outState);
ArrayList<String> names = new ArrayList<>();
ArrayList<String> phones = new ArrayList<>();
ArrayList<String> bodies = new ArrayList<>();
for (Recipient r : items) {
names.add(r.name);
phones.add(r.phoneDigits);
bodies.add(r.body);
}
outState.putStringArrayList(STATE_NAMES, names);
outState.putStringArrayList(STATE_PHONES, phones);
outState.putStringArrayList(STATE_BODIES, bodies);
}

private void restoreItems(Bundle state) {
ArrayList<String> names = state.getStringArrayList(STATE_NAMES);
ArrayList<String> phones = state.getStringArrayList(STATE_PHONES);
ArrayList<String> bodies = state.getStringArrayList(STATE_BODIES);
if (names == null || phones == null || bodies == null) {
return;
}
int count = Math.min(names.size(), Math.min(phones.size(), bodies.size()));
for (int i = 0; i < count; i++) {
String digits = phones.get(i);
items.add(new Recipient(names.get(i), digits, SmsParser.formatPhone(digits), bodies.get(i)));
}
rebuildList();
}

@Override
protected void onDestroy() {
handler.removeCallbacksAndMessages(null);
if (receiverRegistered) {
try {
unregisterReceiver(smsSentReceiver);
} catch (Exception ignored) {
// already unregistered
}
receiverRegistered = false;
}
super.onDestroy();
}

private void bindViews() {
rootView = findViewById(R.id.root);
headerView = findViewById(R.id.header);
bottomBarView = findViewById(R.id.bottomBar);
listContainer = findViewById(R.id.listContainer);
emptyState = findViewById(R.id.emptyState);
summaryText = findViewById(R.id.summaryText);
pasteButton = findViewById(R.id.pasteButton);
clearButton = findViewById(R.id.clearButton);
sendButton = findViewById(R.id.sendButton);
}

private void setupEdgeToEdge() {
WindowInsetsControllerCompat controller =
WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
controller.setAppearanceLightStatusBars(false);
controller.setAppearanceLightNavigationBars(true);

final int headerLeft = headerView.getPaddingLeft();
final int headerTop = headerView.getPaddingTop();
final int headerRight = headerView.getPaddingRight();
final int headerBottom = headerView.getPaddingBottom();
final int barLeft = bottomBarView.getPaddingLeft();
final int barTop = bottomBarView.getPaddingTop();
final int barRight = bottomBarView.getPaddingRight();
final int barBottom = bottomBarView.getPaddingBottom();

ViewCompat.setOnApplyWindowInsetsListener(rootView, (v, insets) -> {
Insets bars = insets.getInsets(
WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
headerView.setPadding(headerLeft + bars.left, headerTop + bars.top,
headerRight + bars.right, headerBottom);
bottomBarView.setPadding(barLeft + bars.left, barTop,
barRight + bars.right, barBottom + bars.bottom);
return insets;
});
ViewCompat.requestApplyInsets(rootView);
}

private void registerSmsReceiver() {
if (receiverRegistered) {
return;
}
IntentFilter filter = new IntentFilter(ACTION_SMS_SENT);
if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
registerReceiver(smsSentReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
} else {
registerReceiver(smsSentReceiver, filter);
}
receiverRegistered = true;
}

private void setupPermissionLauncher() {
smsPermissionLauncher = registerForActivityResult(
new ActivityResultContracts.RequestPermission(), granted -> {
if (granted) {
if (pendingSendAfterPermission) {
pendingSendAfterPermission = false;
showConfirmDialog(selectedItems());
}
} else {
pendingSendAfterPermission = false;
if (!shouldShowRequestPermissionRationale(Manifest.permission.SEND_SMS)) {
showSettingsDialog();
} else {
toast("SMS 권한이 없어 발송할 수 없습니다.");
}
}
});
}

private void setupListeners() {
pasteButton.setOnClickListener(v -> pasteFromClipboard());
clearButton.setOnClickListener(v -> {
if (sending) {
return;
}
items.clear();
rebuildList();
refreshSummary();
});
sendButton.setOnClickListener(v -> onSendButtonClicked());
}

private void handleShareIntent(Intent intent) {
if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) {
return;
}
String text = null;
CharSequence extra = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
if (extra != null) {
text = extra.toString();
}
if (text == null && intent.getClipData() != null && intent.getClipData().getItemCount() > 0) {
CharSequence cs = intent.getClipData().getItemAt(0).coerceToText(this);
if (cs != null) {
text = cs.toString();
}
}
// Consume the intent so a recreated activity does not load the same text twice.
intent.setAction(Intent.ACTION_MAIN);
intent.removeExtra(Intent.EXTRA_TEXT);

if (TextUtils.isEmpty(text)) {
return;
}
int count = loadFromText(text);
if (count > 0) {
toast("공유된 내용에서 " + count + "건을 불러왔습니다.");
} else {
toast("문자 형식을 인식하지 못했어요.\n=== 구분 형식 또는 JSON 배열을 사용해 주세요.");
}
}

private void pasteFromClipboard() {
if (sending) {
return;
}
ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
if (cm == null || !cm.hasPrimaryClip()) {
toast("클립보드에 텍스트가 없습니다.");
return;
}
ClipData clip = cm.getPrimaryClip();
if (clip == null || clip.getItemCount() == 0) {
toast("클립보드에 텍스트가 없습니다.");
return;
}
CharSequence cs = clip.getItemAt(0).coerceToText(this);
String text = cs == null ? "" : cs.toString();
if (text.trim().isEmpty()) {
toast("클립보드에 텍스트가 없습니다.");
return;
}
int count = loadFromText(text);
if (count > 0) {
toast(count + "건을 불러왔습니다.");
} else {
toast("형식을 인식하지 못했어요.\n=== 구분 형식 또는 JSON 배열을 복사해 주세요.");
}
}

/** Parses the text and replaces the current list. Returns the number of parsed recipients. */
private int loadFromText(String text) {
List<Recipient> parsed = SmsParser.parse(text);
if (parsed.isEmpty()) {
return 0;
}
items.clear();
items.addAll(parsed);
rebuildList();
refreshSummary();
return parsed.size();
}

private void rebuildList() {
listContainer.removeAllViews();
LayoutInflater inflater = LayoutInflater.from(this);
for (final Recipient r : items) {
View v = inflater.inflate(R.layout.item_recipient, listContainer, false);
r.view = v;
r.checkBox = v.findViewById(R.id.checkBox);
r.statusView = v.findViewById(R.id.statusBadge);
TextView nameText = v.findViewById(R.id.nameText);
TextView phoneText = v.findViewById(R.id.phoneText);
TextView bodyText = v.findViewById(R.id.bodyText);

nameText.setText(r.name);
phoneText.setText(r.phoneDisplay);
bodyText.setText(r.body);

r.checkBox.setChecked(r.selected);
r.checkBox.setOnCheckedChangeListener((buttonView, isChecked) -> {
r.selected = isChecked;
refreshSummary();
});
renderStatus(r);
listContainer.addView(v);
}
}

private void renderStatus(Recipient r) {
if (r.statusView == null) {
return;
}
r.statusView.setText(r.statusLabel());
int bg;
int fg;
switch (r.status) {
case Recipient.STATUS_SENDING:
bg = 0xFFDBEAFE;
fg = 0xFF1D4ED8;
break;
case Recipient.STATUS_DONE:
bg = 0xFFDCFCE7;
fg = 0xFF15803D;
break;
case Recipient.STATUS_FAILED:
bg = 0xFFFEE2E2;
fg = 0xFFB91C1C;
break;
default:
bg = 0xFFE2E8F0;
fg = 0xFF475569;
break;
}
GradientDrawable d = new GradientDrawable();
d.setShape(GradientDrawable.RECTANGLE);
d.setColor(bg);
d.setCornerRadius(1000f);
r.statusView.setBackground(d);
r.statusView.setTextColor(fg);
}

private List<Recipient> selectedItems() {
List<Recipient> list = new ArrayList<>();
for (Recipient r : items) {
if (r.selected) {
list.add(r);
}
}
return list;
}

private void refreshSummary() {
int total = items.size();
int selected = 0;
for (Recipient r : items) {
if (r.selected) {
selected++;
}
}

if (sending) {
int pos = Math.min(queuePos + 1, sendQueue.size());
summaryText.setText("발송 중 " + pos + "/" + sendQueue.size() + "건");
} else if (total == 0) {
summaryText.setText("불러온 문자가 없습니다");
} else {
summaryText.setText("전체 " + total + "건 · 선택 " + selected + "건");
}

boolean canSend = !sending && selected > 0;
sendButton.setText(sending ? "발송 중..." : "선택한 " + selected + "건 발송");
sendButton.setEnabled(canSend);
sendButton.setAlpha(canSend ? 1f : 0.45f);
pasteButton.setEnabled(!sending);
clearButton.setEnabled(!sending && total > 0);

emptyState.setVisibility(total == 0 ? View.VISIBLE : View.GONE);
listContainer.setVisibility(total == 0 ? View.GONE : View.VISIBLE);
}

private void onSendButtonClicked() {
if (sending) {
return;
}
List<Recipient> targets = selectedItems();
if (targets.isEmpty()) {
toast("선택한 항목이 없습니다.");
return;
}
if (checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
pendingSendAfterPermission = true;
showPermissionDialog();
return;
}
showConfirmDialog(targets);
}

private void showPermissionDialog() {
new MaterialAlertDialogBuilder(this)
.setTitle("SMS 권한 필요")
.setMessage("문자를 보내려면 SMS 발송 권한이 필요합니다.\n\n이 앱은 인터넷 권한이 없어 어떤 내용도 외부로 나가지 않습니다.")
.setNegativeButton("취소", (d, w) -> pendingSendAfterPermission = false)
.setPositiveButton("권한 요청", (d, w) -> smsPermissionLauncher.launch(Manifest.permission.SEND_SMS))
.show();
}

private void showSettingsDialog() {
new MaterialAlertDialogBuilder(this)
.setTitle("SMS 권한이 꺼져 있습니다")
.setMessage("설정에서 '문자 보내기(SMS)' 권한을 켜야 발송할 수 있습니다.\n\n설정 > 애플리케이션 > MJ 문자 발송기 > 권한 > SMS")
.setNegativeButton("닫기", null)
.setPositiveButton("설정 열기", (d, w) -> {
try {
Intent i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
i.setData(android.net.Uri.fromParts("package", getPackageName(), null));
startActivity(i);
} catch (Exception e) {
toast("설정 앱을 열 수 없습니다.");
}
})
.show();
}

private void showConfirmDialog(List<Recipient> targets) {
if (targets.isEmpty()) {
return;
}
StringBuilder sb = new StringBuilder();
sb.append("총 ").append(targets.size()).append("건을 발송합니다.\n\n");
int limit = Math.min(targets.size(), 15);
for (int i = 0; i < limit; i++) {
Recipient r = targets.get(i);
sb.append("· ").append(r.name).append(" (").append(r.phoneDisplay).append(")\n");
}
if (targets.size() > limit) {
sb.append("· 외 ").append(targets.size() - limit).append("명\n");
}
sb.append("\n[발송]을 누르면 실제로 문자가 발송됩니다. 발송 후에는 취소할 수 없습니다.");

new MaterialAlertDialogBuilder(this)
.setTitle("문자 발송 확인")
.setMessage(sb.toString().trim())
.setNegativeButton("취소", null)
.setPositiveButton("발송", (d, w) -> startSending(targets))
.show();
}

private void startSending(List<Recipient> targets) {
if (sending) {
return;
}
sending = true;
sentOkCount = 0;
sentFailCount = 0;
queuePos = 0;
currentIndex = -1;
sendQueue.clear();
sendQueue.addAll(targets);

for (Recipient r : targets) {
r.status = Recipient.STATUS_IDLE;
r.statusDetail = "";
renderStatus(r);
}
refreshSummary();
sendNextInQueue();
}

private void sendNextInQueue() {
if (!sending) {
return;
}
if (queuePos >= sendQueue.size()) {
finishSending();
return;
}
final Recipient r = sendQueue.get(queuePos);
currentIndex = items.indexOf(r);
r.status = Recipient.STATUS_SENDING;
r.statusDetail = "";
renderStatus(r);
refreshSummary();

if (TextUtils.isEmpty(r.body)) {
failCurrentItem("내용 없음");
return;
}

SmsManager smsManager = getSmsManager();
if (smsManager == null) {
failCurrentItem("SMS 미지원 기기");
return;
}

ArrayList<String> parts;
try {
parts = smsManager.divideMessage(r.body);
} catch (Exception e) {
parts = null;
}
if (parts == null || parts.isEmpty()) {
parts = new ArrayList<>();
parts.add(r.body);
}

currentTotalParts = parts.size();
currentPendingParts = parts.size();
currentFailedParts = 0;
currentFailureCode = Activity.RESULT_OK;

ArrayList<PendingIntent> sentIntents = new ArrayList<>(parts.size());
for (int i = 0; i < parts.size(); i++) {
Intent sentIntent = new Intent(ACTION_SMS_SENT);
sentIntent.setPackage(getPackageName());
sentIntent.putExtra(EXTRA_ITEM, currentIndex);
sentIntent.putExtra(EXTRA_PART, i);
int flags = PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_IMMUTABLE;
sentIntents.add(PendingIntent.getBroadcast(this, nextRequestCode++, sentIntent, flags));
}

try {
smsManager.sendMultipartTextMessage(r.phoneDigits, null, parts, sentIntents, null);
} catch (Exception e) {
currentPendingParts = 0;
failCurrentItem("발송 오류 (" + e.getClass().getSimpleName() + ")");
}
}

private void failCurrentItem(String detail) {
currentFailedParts = Math.max(1, currentTotalParts);
finishCurrentItem(detail);
}

private void finishCurrentItem() {
finishCurrentItem(null);
}

private void finishCurrentItem(String forcedDetail) {
if (!sending || currentIndex < 0 || currentIndex >= items.size()) {
return;
}
Recipient r = items.get(currentIndex);
if (forcedDetail != null) {
r.status = Recipient.STATUS_FAILED;
r.statusDetail = forcedDetail;
sentFailCount++;
} else if (currentFailedParts == 0) {
r.status = Recipient.STATUS_DONE;
r.statusDetail = "";
sentOkCount++;
// Uncheck so the same message is not sent twice by accident.
r.selected = false;
if (r.checkBox != null) {
r.checkBox.setChecked(false);
}
} else {
r.status = Recipient.STATUS_FAILED;
if (currentFailedParts >= currentTotalParts) {
r.statusDetail = failureText(currentFailureCode);
} else {
r.statusDetail = "일부 실패 " + currentFailedParts + "/" + currentTotalParts;
}
sentFailCount++;
}
renderStatus(r);
refreshSummary();

currentIndex = -1;
queuePos++;
handler.postDelayed(this::sendNextInQueue, 400);
}

private void finishSending() {
sending = false;
currentIndex = -1;
sendQueue.clear();
refreshSummary();
String msg = "발송 완료 " + sentOkCount + "건";
if (sentFailCount > 0) {
msg += " · 실패 " + sentFailCount + "건";
}
toast(msg);
}

private static String failureText(int code) {
switch (code) {
case SmsManager.RESULT_ERROR_GENERIC_FAILURE:
return "전송 실패";
case SmsManager.RESULT_ERROR_NO_SERVICE:
return "서비스 없음";
case SmsManager.RESULT_ERROR_NULL_PDU:
return "PDU 오류";
case SmsManager.RESULT_ERROR_RADIO_OFF:
return "비행기 모드";
case SmsManager.RESULT_ERROR_LIMIT_EXCEEDED:
return "한도 초과";
case SmsManager.RESULT_ERROR_FDN_CHECK_FAILURE:
return "발신 제한";
default:
return "오류 " + code;
}
}

private SmsManager getSmsManager() {
try {
if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
SmsManager sm = getSystemService(SmsManager.class);
if (sm != null) {
return sm;
}
}
return SmsManager.getDefault();
} catch (Exception e) {
return null;
}
}

private void toast(String message) {
Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
}
}
