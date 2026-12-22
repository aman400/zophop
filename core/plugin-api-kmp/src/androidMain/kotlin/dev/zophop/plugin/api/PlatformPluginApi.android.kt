package dev.zophop.plugin.api

import android.content.Context
import android.os.Parcel
import android.os.Parcelable
import kotlinx.parcelize.Parceler
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.TypeParceler

actual typealias PlatformParcelable = Parcelable

actual typealias CommonParcelize = Parcelize

actual typealias PlatformParceler<T> = Parceler<T>

actual typealias CommonTypeParceler<T, P> = TypeParceler<T, P>

actual object StringPairParceler : Parceler<Pair<String, String>> {
    override fun create(parcel: Parcel): Pair<String, String> {
        val first = parcel.readString().orEmpty()
        val second = parcel.readString().orEmpty()
        return Pair(first, second)
    }

    override fun Pair<String, String>.write(
        parcel: Parcel,
        flags: Int,
    ) {
        parcel.writeString(first)
        parcel.writeString(second)
    }
}

actual typealias PlatformContext = Context
