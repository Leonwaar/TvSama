package android.system;

public final class StructStat {
    public final long st_size, st_blocks, st_mtime, st_blksize = 4096;
    public StructStat(long size, long blocks, long mtime) { st_size = size; st_blocks = blocks; st_mtime = mtime; }
}
