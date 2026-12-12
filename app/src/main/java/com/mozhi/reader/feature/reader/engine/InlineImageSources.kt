package com.mozhi.reader.feature.reader.engine

import com.mozhi.reader.core.library.BookInlineImage

/** Groups stored book images by chapter for the typesetter. */
internal fun List<BookInlineImage>.asInlineImageSources(): Map<Int, List<InlineImageSource>> =
    groupBy { it.chapterIndex }.mapValues { (_, images) ->
        images.map { image ->
            InlineImageSource(
                charOffset = image.charOffset,
                imagePath = image.imagePath,
                pixelWidth = image.pixelWidth,
                pixelHeight = image.pixelHeight,
                altText = image.altText
            )
        }
    }
