package dev.offlinecbdc.relay;

import androidx.room.*;
import androidx.annotation.NonNull;

@Database(entities={PhoneStore.Snapshot.class},version=1,exportSchema=true)
public abstract class PhoneStore extends RoomDatabase {
    @Entity(tableName="wallet")
    public static class Snapshot {
        @PrimaryKey public int id;
        public long version;
        @NonNull public byte[] ciphertext;
        public Snapshot(int id,long version,@NonNull byte[] ciphertext) {
            this.id=id; this.version=version; this.ciphertext=ciphertext;
        }
    }
    @Dao public interface Records {
        @Query("select * from wallet where id=1") Snapshot read();
        @Insert void initialize(Snapshot snapshot);
        @Query("update wallet set version=version+1,ciphertext=:data where id=1 and version=:prior")
        int replace(long prior,byte[] data);
    }
    public abstract Records records();
}
