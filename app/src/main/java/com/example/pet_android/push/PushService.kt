package com.example.pet_android.push

import cn.jpush.android.service.JCommonService

/**
 * Required by JPush SDK 5.x.
 * This service maintains the long-lived connection for push notifications.
 * Must be registered in AndroidManifest.xml.
 */
class PushService : JCommonService()
