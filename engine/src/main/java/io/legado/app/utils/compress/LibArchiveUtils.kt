package io.legado.app.utils.compress

import android.os.ParcelFileDescriptor
import java.io.File
import java.io.InputStream

/**
 * engine 版 LibArchive stub：原实现依赖 libarchive native 库（rar/7z 等），
 * 书源最小闭环只需 zip（ZipUtils 基于 java.util.zip 保留），其余格式调用即抛错。
 */
object LibArchiveUtils {

    fun openArchive(inputStream: InputStream): Long {
        throw UnsupportedOperationException("engine 不支持 libarchive 格式（rar/7z 等）")
    }

    fun openArchive(pfd: ParcelFileDescriptor): Long {
        throw UnsupportedOperationException("engine 不支持 libarchive 格式（rar/7z 等）")
    }

    fun unArchive(
        pfd: ParcelFileDescriptor,
        destDir: File,
        filter: ((String) -> Boolean)? = null
    ): List<File> {
        throw UnsupportedOperationException("engine 不支持 libarchive 格式（rar/7z 等）")
    }

    fun getFilesName(pfd: ParcelFileDescriptor, filter: ((String) -> Boolean)?): List<String> {
        throw UnsupportedOperationException("engine 不支持 libarchive 格式（rar/7z 等）")
    }

    fun getByteArrayContent(inputStream: InputStream, path: String): ByteArray? {
        throw UnsupportedOperationException("engine 不支持 libarchive 格式（rar/7z 等）")
    }
}
