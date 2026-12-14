package com.eswar.audiobridge;

interface IShizukuAudioService {
    String startStream(String hostsCsv, int port, int chunkBytes, boolean autoReconnect);
    void stopStream();
    boolean isStreaming();
    String getStatusText();
    void destroy();
}
