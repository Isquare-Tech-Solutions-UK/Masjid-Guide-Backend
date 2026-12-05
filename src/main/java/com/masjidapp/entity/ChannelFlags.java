package com.masjidapp.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Where an event or announcement shows. All true unless the admin turns one off. */
@Embeddable
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChannelFlags {

    @Builder.Default
    @Column(name = "show_on_app", nullable = false)
    private boolean app = true;

    @Builder.Default
    @Column(name = "show_on_website", nullable = false)
    private boolean website = true;

    @Builder.Default
    @Column(name = "show_on_tv", nullable = false)
    private boolean tv = true;

    public static ChannelFlags everywhere() {
        return new ChannelFlags(true, true, true);
    }

    public boolean shownOn(Channel channel) {
        return switch (channel) {
            case APP -> app;
            case WEBSITE -> website;
            case TV -> tv;
        };
    }

    /** A copy with each given value changed; null leaves that channel as it is. */
    public ChannelFlags with(Boolean app, Boolean website, Boolean tv) {
        return new ChannelFlags(app != null ? app : this.app, website != null ? website : this.website,
                tv != null ? tv : this.tv);
    }
}
