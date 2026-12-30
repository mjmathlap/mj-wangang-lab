package com.mjmath.smssender;

import android.view.View;
import android.widget.CheckBox;
import android.widget.TextView;

/** One parsed recipient: name, phone number and exact message body, plus its send state. */
class Recipient {

static final int STATUS_IDLE = 0;
static final int STATUS_SENDING = 1;
static final int STATUS_DONE = 2;
static final int STATUS_FAILED = 3;

final String name;
final String phoneDigits;
final String phoneDisplay;
final String body;

boolean selected = true;
int status = STATUS_IDLE;
String statusDetail = "";

// View references (bound when the card is inflated)
View view;
CheckBox checkBox;
TextView statusView;

Recipient(String name, String phoneDigits, String phoneDisplay, String body) {
this.name = name;
this.phoneDigits = phoneDigits;
this.phoneDisplay = phoneDisplay;
this.body = body;
}

String statusLabel() {
switch (status) {
case STATUS_SENDING:
return "발송 중...";
case STATUS_DONE:
return "발송 완료";
case STATUS_FAILED:
return statusDetail.isEmpty() ? "실패" : "실패 (" + statusDetail + ")";
default:
return "대기";
}
}
}
