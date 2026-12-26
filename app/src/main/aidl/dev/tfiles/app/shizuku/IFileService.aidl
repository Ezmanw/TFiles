package dev.tfiles.app.shizuku;

import android.os.ParcelFileDescriptor;

interface IFileService {
    // Transaction code Shizuku uses to stop the service.
    void destroy() = 16777114;

    // Entries are streamed, because a large folder doesn't fit in one binder transaction.
    // Null when the folder can't be read.
    ParcelFileDescriptor list(String path) = 1;
    // { exists, isDir, size, modified, isLink }
    long[] stat(String path) = 2;
    boolean mkdir(String path) = 3;
    boolean deleteOne(String path) = 4;
    boolean rename(String from, String to) = 5;
    ParcelFileDescriptor open(String path, boolean write) = 6;
    void setModified(String path, long time) = 7;

    // Installing one app from one or more APKs. The service creates the pipes, because it isn't
    // allowed to read this app's own files. Strings starting with "!" are failures.
    String installBegin(long totalSize, int userId) = 8;
    ParcelFileDescriptor installWrite(String session, int index, long size) = 9;
    // Null on success, otherwise the reason.
    String installFinish(String session) = 10;
    void installAbandon(String session) = 11;
}
