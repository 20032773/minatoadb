package org.adaway.db;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.TypeConverters;
import androidx.sqlite.db.SupportSQLiteDatabase;

import org.adaway.R;
import org.adaway.db.converter.ListTypeConverter;
import org.adaway.db.converter.ZonedDateTimeConverter;
import org.adaway.db.dao.HostEntryDao;
import org.adaway.db.dao.HostListItemDao;
import org.adaway.db.dao.HostsSourceDao;
import org.adaway.db.entity.HostListItem;
import org.adaway.db.entity.HostsSource;
import org.adaway.db.entity.HostEntry;
import org.adaway.util.AppExecutors;
import org.adaway.util.Constants;

import static org.adaway.db.Migrations.MIGRATION_1_2;
import static org.adaway.db.Migrations.MIGRATION_2_3;
import static org.adaway.db.Migrations.MIGRATION_3_4;
import static org.adaway.db.Migrations.MIGRATION_4_5;
import static org.adaway.db.Migrations.MIGRATION_5_6;
import static org.adaway.db.Migrations.MIGRATION_6_7;
import static org.adaway.db.entity.HostsSource.USER_SOURCE_ID;
import static org.adaway.db.entity.HostsSource.USER_SOURCE_URL;

/**
 * This class is the application database based on Room.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
@Database(entities = {HostsSource.class, HostListItem.class, HostEntry.class}, version = 7)
@TypeConverters({ListTypeConverter.class, ZonedDateTimeConverter.class})
public abstract class AppDatabase extends RoomDatabase {
    /**
     * The additional built-in hosts sources, added disabled: the user picks the ones to use.<br>
     * They use the hosts format so they work in both root and VPN modes.
     */
    private static final BuiltinSource[] EXTRA_SOURCES = {
            new BuiltinSource(R.string.hosts_hagezi_normal_source,
                    "https://raw.githubusercontent.com/hagezi/dns-blocklists-legacy/main/hosts/multi.txt"),
            new BuiltinSource(R.string.hosts_hagezi_pro_source,
                    "https://raw.githubusercontent.com/hagezi/dns-blocklists-legacy/main/hosts/pro.txt"),
            new BuiltinSource(R.string.hosts_easyprivacy_source,
                    "https://raw.githubusercontent.com/ProgramComputer/Easylist_hosts/main/EasyPrivacy/hosts"),
            new BuiltinSource(R.string.hosts_easylist_china_source,
                    "https://raw.githubusercontent.com/ProgramComputer/Easylist_hosts/main/EasyListChina+EasyList/hosts"),
    };
    /**
     * The version of the built-in source list: increase it when adding {@link #EXTRA_SOURCES}.
     */
    private static final int BUILTIN_SOURCES_VERSION = 1;
    private static final String BUILTIN_SOURCES_VERSION_KEY = "builtinSourcesVersion";
    /**
     * The database singleton instance.
     */
    private static volatile AppDatabase instance;

    /**
     * Get the database instance.
     *
     * @param context The application context.
     * @return The database instance.
     */
    public static AppDatabase getInstance(Context context) {
        if (instance == null) {
            synchronized (AppDatabase.class) {
                if (instance == null) {
                    instance = Room.databaseBuilder(
                            context.getApplicationContext(),
                            AppDatabase.class,
                            "app.db"
                    ).addCallback(new Callback() {
                        @Override
                        public void onCreate(@NonNull SupportSQLiteDatabase db) {
                            AppExecutors.getInstance().diskIO().execute(
                                    () -> AppDatabase.initialize(context, instance)
                            );
                        }
                    }).addMigrations(
                            MIGRATION_1_2,
                            MIGRATION_2_3,
                            MIGRATION_3_4,
                            MIGRATION_4_5,
                            MIGRATION_5_6,
                            MIGRATION_6_7
                    ).build();
                    // Offer the built-in sources added since the database was created
                    AppExecutors.getInstance().diskIO().execute(
                            () -> AppDatabase.addMissingBuiltinSources(context, instance)
                    );
                }
            }
        }
        return instance;
    }

    /**
     * Initialize the database content.
     */
    private static void initialize(Context context, AppDatabase database) {
        // Check if there is no hosts source
        HostsSourceDao hostsSourceDao = database.hostsSourceDao();
        if (!hostsSourceDao.getAll().isEmpty()) {
            return;
        }
        // User list
        HostsSource userSource = new HostsSource();
        userSource.setLabel(context.getString(R.string.hosts_user_source));
        userSource.setId(USER_SOURCE_ID);
        userSource.setUrl(USER_SOURCE_URL);
        userSource.setAllowEnabled(true);
        userSource.setRedirectEnabled(true);
        hostsSourceDao.insert(userSource);
        // AdAway official
        HostsSource source1 = new HostsSource();
        source1.setLabel(context.getString(R.string.hosts_adaway_source));
        source1.setUrl("https://adaway.org/hosts.txt");
        hostsSourceDao.insert(source1);
        // StevenBlack
        HostsSource source2 = new HostsSource();
        source2.setLabel(context.getString(R.string.hosts_stevenblack_source));
        source2.setUrl("https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts");
        hostsSourceDao.insert(source2);
        // Pete Lowe
        HostsSource source3 = new HostsSource();
        source3.setLabel(context.getString(R.string.hosts_peterlowe_source));
        source3.setUrl("https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext");
        hostsSourceDao.insert(source3);
        // Additional built-in sources
        insertExtraSources(context, hostsSourceDao);
    }

    /**
     * Check whether a source is an optional built-in source (added disabled, enabled by the user).
     *
     * @param url The source URL.
     * @return {@code true} if the source is an optional built-in source, {@code false} otherwise.
     */
    public static boolean isOptionalBuiltinSource(String url) {
        for (BuiltinSource builtinSource : EXTRA_SOURCES) {
            if (builtinSource.url.equals(url)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Add the built-in sources an existing database does not know yet, once (a deleted one is not
     * added back).
     */
    private static void addMissingBuiltinSources(Context context, AppDatabase database) {
        SharedPreferences preferences = context.getSharedPreferences(Constants.PREFS_NAME, Context.MODE_PRIVATE);
        if (preferences.getInt(BUILTIN_SOURCES_VERSION_KEY, 0) >= BUILTIN_SOURCES_VERSION) {
            return;
        }
        HostsSourceDao hostsSourceDao = database.hostsSourceDao();
        // A new database is filled by initialize(), queued after this task on the same executor
        if (hostsSourceDao.getAll().isEmpty()) {
            return;
        }
        insertExtraSources(context, hostsSourceDao);
    }

    private static void insertExtraSources(Context context, HostsSourceDao hostsSourceDao) {
        for (BuiltinSource builtinSource : EXTRA_SOURCES) {
            HostsSource source = new HostsSource();
            source.setLabel(context.getString(builtinSource.label));
            source.setUrl(builtinSource.url);
            source.setEnabled(false);
            // Ignored if the user already added this URL
            hostsSourceDao.insert(source);
        }
        context.getSharedPreferences(Constants.PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(BUILTIN_SOURCES_VERSION_KEY, BUILTIN_SOURCES_VERSION)
                .apply();
    }

    private static class BuiltinSource {
        private final int label;
        private final String url;

        BuiltinSource(int label, String url) {
            this.label = label;
            this.url = url;
        }
    }

    /**
     * Get the hosts source DAO.
     *
     * @return The hosts source DAO.
     */
    public abstract HostsSourceDao hostsSourceDao();

    /**
     * Get the hosts list item DAO.
     *
     * @return The hosts list item DAO.
     */
    public abstract HostListItemDao hostsListItemDao();

    /**
     * Get the hosts entry DAO.
     *
     * @return The hosts entry DAO.
     */
    public abstract HostEntryDao hostEntryDao();
}
