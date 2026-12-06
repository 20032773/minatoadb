package org.adaway.db.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * This class is a list item matching a host, with its source (see the domain check).
 */
public class HostRuleMatch {
    /**
     * The item host: the checked host or a subdomain wildcard ({@code *.example.com}).
     */
    @NonNull
    public String host = "";
    /**
     * The item type value (see {@link ListType#getValue()}).
     */
    public int type;
    @Nullable
    public String redirection;
    public boolean enabled;
    public int sourceId;
    @NonNull
    public String sourceLabel = "";
    public boolean sourceEnabled;

    /**
     * Get the item type.
     *
     * @return The item type.
     */
    public ListType getType() {
        return ListType.fromValue(this.type);
    }
}
