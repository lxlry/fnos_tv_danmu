package com.fntv.app.api.model;

import com.google.gson.annotations.SerializedName;

/** GET /v/api/v1/person/{guid} */
public class PersonProfile {
    public String guid;
    public String name;
    @SerializedName("original_name")
    public String originalName;
    public String profile;
    @SerializedName("profile_path")
    public String profilePath;
    public String biography;

    public String photoPath() {
        if (profile != null && !profile.isEmpty()) return profile;
        return profilePath;
    }
}
