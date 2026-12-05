package com.masjidapp.service;

import java.util.Map;

public interface FcmService {

    /**
     * Send a push notification to all devices subscribed to the given Firebase topic.
     *
     * @param topic Firebase topic name: always a masjid's own, from
     *              {@link com.masjidapp.push.PushTopic} (e.g. "m-{masjidId}-events")
     * @param title notification title
     * @param body  notification body text
     * @param data  optional key-value data payload (e.g. type, id for deep linking)
     */
    void sendToTopic(String topic, String title, String body, Map<String, String> data);

    /**
     * Send a data-only message (no visible notification), so the app refreshes quietly.
     */
    void sendDataToTopic(String topic, Map<String, String> data);
}
