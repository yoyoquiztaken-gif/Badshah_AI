package com.badshah.ai.service

import android.app.admin.DeviceAdminReceiver

/** Only used for DevicePolicyManager.lockNow(). Deactivate any time: Settings > Security > Device admin apps. */
class BadshahAdminReceiver : DeviceAdminReceiver()
