package com.eanyatonic.cctvViewer;

/**
 * First-class live stream provider abstraction shared equally by Yangshipin (1080p primary)
 * and CCTV.com (automatic fallback & free source for VIP-locked channels).
 */
public interface StreamSource {

    String id();

    String label();

    String qualityBadge();

    boolean supports(ChannelCatalog.Channel channel);

    String buildUrl(ChannelCatalog.Channel channel);

    String togglePlayJs();

    String fullscreenJs();

    StreamSource fallbackFor(ChannelCatalog.Channel channel);

    StreamSource CCTV = new CctvWebSource();
    StreamSource YANGSHIPIN = new YangshipinSource();

    static StreamSource fromId(String id) {
        if (ChannelCatalog.SOURCE_CCTV.equals(id)) {
            return CCTV;
        }
        if (ChannelCatalog.SOURCE_YSP.equals(id)) {
            return YANGSHIPIN;
        }
        return null;
    }

    /**
     * Resolves the preferred primary source for a channel, honoring user override when supported
     * and prioritizing Yangshipin 1080p unless the channel is VIP-only or CCTV-only.
     */
    static StreamSource resolvePrimary(ChannelCatalog.Channel channel, String savedPref) {
        if (channel == null) {
            return CCTV;
        }
        StreamSource pref = fromId(savedPref);
        if (pref != null && pref.supports(channel)) {
            return pref;
        }
        if (YANGSHIPIN.supports(channel) && (channel.local || !channel.yspVipOnly)) {
            return YANGSHIPIN;
        }
        return CCTV.supports(channel) ? CCTV : YANGSHIPIN;
    }

    /**
     * Returns the alternate source for manual switching, or {@code null} if only one source exists.
     */
    static StreamSource alternateFor(ChannelCatalog.Channel channel, StreamSource current) {
        if (channel == null || current == null) {
            return null;
        }
        StreamSource candidate = YANGSHIPIN.id().equals(current.id()) ? CCTV : YANGSHIPIN;
        return candidate.supports(channel) ? candidate : null;
    }

    final class YangshipinSource implements StreamSource {
        @Override
        public String id() {
            return ChannelCatalog.SOURCE_YSP;
        }

        @Override
        public String label() {
            return "央视频";
        }

        @Override
        public String qualityBadge() {
            return "央视频 · 1080P";
        }

        @Override
        public boolean supports(ChannelCatalog.Channel channel) {
            return channel != null && channel.yspPid != null && !channel.yspPid.isEmpty();
        }

        @Override
        public String buildUrl(ChannelCatalog.Channel channel) {
            return supports(channel) ? "https://www.yangshipin.cn/tv/home?pid=" + channel.yspPid : null;
        }

        @Override
        public String togglePlayJs() {
            return PageScripts.YSP_TOGGLE_PLAY_JS;
        }

        @Override
        public String fullscreenJs() {
            return PageScripts.YSP_FULLSCREEN_JS;
        }

        @Override
        public StreamSource fallbackFor(ChannelCatalog.Channel channel) {
            return CCTV.supports(channel) ? CCTV : null;
        }
    }

    final class CctvWebSource implements StreamSource {
        @Override
        public String id() {
            return ChannelCatalog.SOURCE_CCTV;
        }

        @Override
        public String label() {
            return "央视网";
        }

        @Override
        public String qualityBadge() {
            return "央视网";
        }

        @Override
        public boolean supports(ChannelCatalog.Channel channel) {
            return channel != null && !channel.local && channel.cctvUrl != null && !channel.cctvUrl.isEmpty();
        }

        @Override
        public String buildUrl(ChannelCatalog.Channel channel) {
            return supports(channel) ? channel.cctvUrl : null;
        }

        @Override
        public String togglePlayJs() {
            return PageScripts.CCTV_TOGGLE_PLAY_JS;
        }

        @Override
        public String fullscreenJs() {
            return PageScripts.CCTV_FULLSCREEN_JS;
        }

        @Override
        public StreamSource fallbackFor(ChannelCatalog.Channel channel) {
            return null;
        }
    }
}
