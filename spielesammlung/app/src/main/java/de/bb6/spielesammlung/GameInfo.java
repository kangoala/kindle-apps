package de.bb6.spielesammlung;

/** Ein Spiel der Sammlung mit der eingebauten Version. */
public final class GameInfo {
    public final String id, name, activity, versionName, category, emoji, description, branch, commit;
    public final int versionCode, minSdk;

    public GameInfo(String id, String name, String activity, String versionName, int versionCode, int minSdk,
                    String category, String emoji, String description, String branch, String commit) {
        this.id = id;
        this.name = name;
        this.activity = activity;
        this.versionName = versionName;
        this.versionCode = versionCode;
        this.minSdk = minSdk;
        this.category = category;
        this.emoji = emoji;
        this.description = description;
        this.branch = branch;
        this.commit = commit;
    }
}
