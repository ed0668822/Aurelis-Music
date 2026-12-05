// SPDX-FileCopyrightText: © 2026 Aurelis
package com.music.aurelis.ui.replay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.music.aurelis.R
import com.music.aurelis.data.stats.ReplaySummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * A single 9:16 scene, in logical 360 × 640 units. The live story, share PNG
 * and deterministic video renderer all use this drawing code, with the same
 * scene clock. No UI chrome or touch state is baked into exported pictures.
 */
internal class ReplayScene(
    private val context: Context,
    private val summary: ReplaySummary,
    private val artwork: Map<String, Bitmap?>,
) {
    private val type = Fonts(context)
    val pages = summary.replayPages()
    private val songs = summary.songRows(5)
    private val artists = summary.artistRows(5)
    private val albums = summary.albumRows(5)
    private val genres = summary.genreRows(5)
    private val moments = summary.replayMoments(context)
    private val label = "AURELIS REPLAY / " + summary.localizedLabel(context).uppercase()
    private val white = Color.WHITE
    private val muted = 0xFFC7D2EE.toInt()
    private val logo = context.getDrawable(R.drawable.ic_logo)?.mutate()?.apply { setTint(Color.WHITE) }

    fun description(page: ReplayStoryPage): String = when (page) {
        ReplayStoryPage.MINUTES -> tr(R.string.minutes_listened) + ": " + formatMinutes(summary.totalMs)
        ReplayStoryPage.SONGS -> tr(R.string.top_songs) + ": " + songs.joinToString { it.title }
        ReplayStoryPage.ARTISTS -> tr(R.string.top_artists) + ": " + artists.joinToString { it.title }
        ReplayStoryPage.ALBUMS -> tr(R.string.top_albums) + ": " + albums.joinToString { it.title }
        ReplayStoryPage.GENRES -> tr(R.string.top_genres) + ": " + genres.joinToString { it.title }
        ReplayStoryPage.ANNUAL_MOMENTS -> moments.joinToString { it.first + ": " + it.second }
        ReplayStoryPage.SUMMARY -> tr(R.string.replay2_summary) + ", " + formatMinutes(summary.totalMs) + " " + tr(R.string.minutes) + ", " + songs.joinToString { it.title } + ", " + artists.joinToString { it.title }
        else -> tr(R.string.replay2_intro)
    }

    fun draw(
        canvas: Canvas, width: Float, height: Float, page: ReplayStoryPage,
        elapsedMs: Long, track: ReplayTrack? = null, playing: Boolean = false,
        motion: Boolean = true, includeProgress: Boolean = true, includeBrand: Boolean = true,
    ) {
        val saved = canvas.save()
        canvas.scale(width / 360f, height / 640f)
        val time = if (motion) elapsedMs.coerceAtLeast(0L) else 1_500L
        val palette = page.replayColors()
        val accent = when (page) {
            ReplayStoryPage.INTRO -> 0xFF4A71E9.toInt()
            ReplayStoryPage.MINUTES -> 0xFF668AFF.toInt()
            ReplayStoryPage.SONGS -> 0xFFA789FF.toInt()
            ReplayStoryPage.ARTISTS -> 0xFF70AAFF.toInt()
            ReplayStoryPage.ALBUMS -> 0xFFD49E70.toInt()
            ReplayStoryPage.GENRES -> 0xFF37BEBD.toInt()
            ReplayStoryPage.SUMMARY -> 0xFF557FFF.toInt()
            else -> 0xFFC28DFF.toInt()
        }
        val backdrop = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 360f, 640f, palette.first.toInt(), palette.second.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, 360f, 640f, backdrop)
        val phase = if (motion) sin(time / 3400.0).toFloat() else 0f
        backdrop.shader = RadialGradient(118f + 42f * phase, 310f, 268f,
            intArrayOf((accent and 0x00FFFFFF) or 0x44000000, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 360f, 640f, backdrop)
        val orbit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 1f; color = 0x20FFFFFF
        }
        canvas.save()
        canvas.rotate(-28f + 8f * phase, 180f, 395f)
        for (i in 0..2) {
            val offset = i * 15f
            canvas.drawRoundRect(RectF(-52f-offset, 175f-offset, 412f+offset, 615f+offset), 165f, 165f, orbit)
            orbit.color = 0x0DFFFFFF
        }
        canvas.restore()
        val body = canvas.save()
        canvas.clipRect(0f, 72f, 360f, 563f)
        enter(canvas, time, 0) { c ->
            text(c, label, 23f, 105f, 10f, muted, true, 314f)
            when (page) {
                ReplayStoryPage.INTRO -> {
                    tr(R.string.replay2_intro).split('\n').forEachIndexed { i, line ->
                        text(c, line, 23f, 155f + i * 42f, 39f, if (i == 2) 0xFF9EBCFF.toInt() else white, true, 314f)
                    }
                    collage(c, 270f, time, 1.0f)
                    wrapped(c, tr(R.string.replay2_intro_subtitle), 23f, 487f, 14f, muted, false, 310f, 2)
                }
                ReplayStoryPage.MINUTES -> {
                    title(c, tr(R.string.replay2_minutes_title), 23f, 151f, 33f, 3)
                    val value = scaled(summary.minutes, ease(time, 180, 1200))
                    text(c, grouped(value), 23f, 280f, 68f, white, true, 314f)
                    text(c, tr(R.string.minutes_listened), 24f, 307f, 13f, muted, false, 310f)
                    collage(c, 345f, time, 0.86f)
                    text(c, formatMinutes(summary.totalMs), 23f, 525f, 14f, muted, false, 310f)
                }
                ReplayStoryPage.SONGS -> {
                    title(c, tr(R.string.replay2_songs_title), 23f, 153f, 35f, 2)
                    songs.forEachIndexed { i, row ->
                        enter(c, time, 200 + i * 100) { rankCanvas ->
                            val y = 218f + i * 63f
                            rect(rankCanvas, 23f, y, 337f, y + 56f, 8f, 0x14FFFFFF)
                            text(rankCanvas, (i + 1).toString().padStart(2, '0'), 31f, y + 29f, 12f, muted, true, 22f)
                            cover(rankCanvas, row.artworkUrl, row.title, 53f, y + 8f, 40f)
                            text(rankCanvas, row.title, 102f, y + 19f, 14f, white, true, 224f)
                            text(rankCanvas, context.replayCount(row.plays, R.plurals.replay_play_count), 102f, y + 35f, 10f, muted, false, 224f)
                            rect(rankCanvas, 102f, y+42f, 326f, y+45f, 2f, 0x25FFFFFF)
                            val fraction = (row.ms.toDouble() / (songs.firstOrNull()?.ms ?: 1L).coerceAtLeast(1L)).toFloat().coerceIn(0f, 1f)
                            rect(rankCanvas, 102f, y+42f, 102f+224f*fraction*ease(time, 400+i*100, 850), y+45f, 2f, 0xFFBED4FF.toInt())
                        }
                    }
                }
                ReplayStoryPage.ARTISTS -> {
                    title(c, tr(R.string.replay2_artists_title), 23f, 151f, 35f, 2)
                    artists.firstOrNull()?.let { lead ->
                        animatedCover(c, lead.artworkUrl, lead.title, 94f, 216f, 172f, -4f, time, 150)
                        text(c, lead.title, 23f, 436f, 33f, white, true, 314f)
                        text(c, formatListening(context, lead.ms), 23f, 461f, 13f, muted, false, 314f)
                    }
                    var x = 23f
                    var y = 481f
                    artists.drop(1).take(2).forEachIndexed { i, row ->
                        val w = chipWidth((i+2).toString() + " · " + row.title, 146f)
                        if (x+w>337f) { x=23f; y+=31f }
                        if (y<545f) chip(c, (i+2).toString()+" · "+row.title, x, y, w, time, i)
                        x+=w+7f
                    }
                }
                ReplayStoryPage.ALBUMS -> {
                    title(c, tr(R.string.replay2_albums_title), 23f, 151f, 35f, 2)
                    collage(c, 220f, time, 1f, albums)
                    albums.firstOrNull()?.let { lead ->
                        text(c, lead.title, 23f, 423f, 26f, white, true, 314f)
                        text(c, listOfNotNull(lead.subtitle, tr(R.string.top_album)).joinToString(" · "), 23f, 447f, 13f, muted, false, 314f)
                        metric(c, tr(R.string.different_albums), grouped(summary.distinctAlbums.toLong()), 23f, 474f, 153f, 71f, time, 0)
                        metric(c, tr(R.string.minutes_listened), formatMinutes(lead.ms), 184f, 474f, 153f, 71f, time, 1)
                    }
                }
                ReplayStoryPage.GENRES -> {
                    title(c, tr(R.string.replay2_genres_title), 23f, 151f, 35f, 2)
                    text(c, grouped(summary.genres.size.toLong()), 23f, 280f, 70f, 0xFFA2F1E8.toInt(), true, 314f)
                    text(c, tr(R.string.replay2_genres_count), 23f, 307f, 13f, muted, false, 314f)
                    var x = 23f
                    var y = 337f
                    genres.forEachIndexed { i, row ->
                        val w = chipWidth(row.title, 278f)
                        if (x+w>337f) { x=23f; y+=39f }
                        chip(c, row.title, x, y, w, time, i, 34f)
                        x += w+7f
                    }
                    genres.firstOrNull()?.let { wrapped(c, tr(R.string.top_genre) + ": " + it.title, 23f, 525f, 14f, muted, false, 314f, 2) }
                }
                ReplayStoryPage.SUMMARY -> {
                    title(c, tr(R.string.replay2_summary), 23f, 146f, 35f, 2)
                    songs.firstOrNull()?.let { animatedCover(c, it.artworkUrl, it.title, 23f, 205f, 94f, -3f, time, 120) }
                    text(c, grouped(summary.minutes), 128f, 253f, 42f, white, true, 209f)
                    text(c, tr(R.string.minutes_listened), 128f, 273f, 11f, muted, false, 209f)
                    listColumn(c, tr(R.string.top_songs), songs.map { it.title }, 23f, 321f)
                    listColumn(c, tr(R.string.top_artists), artists.map { it.title }, 184f, 321f)
                    metric(c, tr(R.string.top_album), albums.firstOrNull()?.title.orEmpty(), 23f, 476f, 153f, 71f, time, 0)
                    metric(c, tr(R.string.top_genre), genres.firstOrNull()?.title.orEmpty(), 184f, 476f, 153f, 71f, time, 1)
                }
                else -> {
                    title(c, tr(R.string.replay2_moments_title), 23f, 151f, 35f, 2)
                    moments.forEachIndexed { i, pair ->
                        metric(c, pair.first, pair.second, 23f + (i%2)*161f, 222f + (i/2)*103f, 153f, 94f, time, i)
                    }
                }
            }
        }
        canvas.restoreToCount(body)
        track?.let { nowPlaying(canvas, it, time, playing && motion) }
        if (includeProgress) drawSegments(canvas, page, elapsedMs)
        if (includeBrand) drawBrand(canvas, time, motion)
        canvas.restoreToCount(saved)
    }

    /** Fixed overlay on the live pager; the watermark must never travel with a swipe. */
    fun drawChrome(canvas: Canvas, width: Float, height: Float, page: ReplayStoryPage, elapsedMs: Long, motion: Boolean) {
        val saved = canvas.save()
        canvas.scale(width/360f,height/640f)
        drawSegments(canvas,page,elapsedMs)
        drawBrand(canvas,elapsedMs,motion)
        canvas.restoreToCount(saved)
    }

    private fun drawSegments(canvas: Canvas, page: ReplayStoryPage, elapsedMs: Long) {
        val idx = pages.indexOf(page).coerceAtLeast(0)
        val segment = (334f - (pages.size - 1) * 4f) / pages.size
        pages.forEachIndexed { i, item ->
            val x = 13f + i * (segment + 4f)
            rect(canvas, x, 12f, x+segment, 15f, 2f, 0x44FFFFFF)
            val part = when { i<idx -> 1f; i>idx -> 0f; else -> (elapsedMs.toFloat()/item.durationMillis()).coerceIn(0f,1f) }
            if (part>0f) rect(canvas, x, 12f, x+segment*part, 15f, 2f, white)
        }
    }

    private fun drawBrand(canvas: Canvas, time: Long, motion: Boolean) {
        val brand = type.heading(11f, white).apply { textAlign = Paint.Align.RIGHT }
        canvas.drawText("Aurelis Music", 343f, 42f, brand)
        val right = (343f - brand.measureText("Aurelis Music") - 5f).toInt()
        logo?.apply {
            alpha = if (motion) (225 + 30 * sin(time / 650.0)).toInt().coerceIn(0, 255) else 255
            setBounds(right-18, 27, right, 43)
            draw(canvas)
        }
    }

    private fun tr(id: Int) = context.getString(id)
    private fun ease(t: Long, delay: Int, duration: Int): Float {
        val p = ((t-delay).toFloat()/duration).coerceIn(0f, 1f)
        return 1f-(1f-p)*(1f-p)*(1f-p)
    }
    private inline fun enter(c: Canvas, time: Long, delay: Int, block: (Canvas) -> Unit) {
        val p = ease(time, delay, 620)
        val saved = c.save()
        c.translate(0f, (1f-p)*20f)
        if (p<1f) c.saveLayerAlpha(0f, 0f, 360f, 640f, (65f+190f*p).toInt())
        block(c)
        c.restoreToCount(saved)
    }
    private fun rect(c: Canvas, x: Float, y: Float, right: Float, bottom: Float, radius: Float, color: Int) {
        if (right<=x || bottom<=y) return
        c.drawRoundRect(RectF(x,y,right,bottom), radius,radius,Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color=color })
    }
    private fun text(c: Canvas, value: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean, max: Float) {
        val paint = if (bold) type.heading(size, color) else type.body(size,color)
        c.drawText(ellipsised(value,paint,max), x,y,paint)
    }
    private fun wrapped(c: Canvas, value: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean, width: Float, lines: Int) {
        val paint = if (bold) type.heading(size,color) else type.body(size,color)
        val words = value.split(Regex("\\s+")).filter { it.isNotBlank() }
        var line = ""; var row = 0
        for (word in words) {
            val next = if(line.isEmpty()) word else line+" "+word
            if(paint.measureText(next)>width && line.isNotEmpty() && row<lines-1) {
                c.drawText(line,x,y+row*size*1.08f,paint); row++; line=word
            } else line=next
        }
        c.drawText(ellipsised(line,paint,width),x,y+row*size*1.08f,paint)
    }
    private fun title(c: Canvas, value: String, x: Float, y: Float, size: Float, lines: Int) {
        if ('\n' in value) value.split('\n').take(lines).forEachIndexed { i, line ->
            text(c,line,x,y+i*size*1.08f,size,white,true,314f)
        } else wrapped(c,value,x,y,size,white,true,314f,lines)
    }
    private fun cover(c: Canvas, url: String?, fallback: String, x: Float, y: Float, size: Float) {
        val image = url?.let { artwork[it] }
        drawArtwork(c,image,fallback,x,y,size,false)
        if(image==null) {
            val p=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0x44FFFFFF;style=Paint.Style.STROKE;strokeWidth=1f }
            c.drawCircle(x+size/2,y+size/2,size*0.36f,p)
            c.drawCircle(x+size/2,y+size/2,size*0.26f,p)
            p.style=Paint.Style.FILL
            c.drawCircle(x+size/2,y+size/2,size*0.10f,p)
        }
    }
    private fun animatedCover(c: Canvas, url: String?, fallback: String, x: Float, y: Float, size: Float, rotation: Float, time: Long, delay: Int) {
        val e=ease(time,delay,720)
        val sway=sin((time-delay).coerceAtLeast(0L)/850.0).toFloat()
        val breathe=sin(time/1_650.0 + delay/900.0).toFloat()
        val saved=c.save()
        c.translate(0f,(1f-e)*54f + sway*3f + breathe*1.5f)
        c.rotate(rotation+(1f-e)*-25f+sway*1.4f+breathe*0.65f,x+size/2,y+size/2)
        val landing = if(e>0.75f) sin((e-0.75f)*PI/0.25f).toFloat()*0.035f else 0f
        val scale=(0.5f+0.5f*e+landing) * (1f + breathe*0.012f)
        c.scale(scale,scale,x+size/2,y+size/2)
        cover(c,url,fallback,x,y,size)
        c.restoreToCount(saved)
    }
    private fun collage(c: Canvas, top: Float, time: Long, scale: Float, rows: List<ReplayRow> = songs) {
        val list = (rows+artists).distinctBy { it.artworkUrl ?: it.key }.take(3)
        val positions=listOf(Triple(26f,26f,-19f),Triple(181f,15f,15f),Triple(104f,0f,-3f))
        list.forEachIndexed { i, row ->
            val pos=positions[i]
            animatedCover(c,row.artworkUrl,row.title, pos.first,top+pos.second*scale,137f*scale,pos.third,time,i*140)
        }
    }
    private fun chipWidth(label: String, max: Float) = (type.body(12f,white,true).measureText(label)+22f).coerceIn(42f,max)
    private fun chip(c: Canvas, label: String,x:Float,y:Float,width:Float,time:Long,index:Int,height:Float=27f) {
        enter(c,time,250+index*100) { layer ->
            rect(layer,x,y,x+width,y+height,16f,0x18FFFFFF)
            text(layer,label,x+10f,y+height*0.65f,12f,white,true,width-20f)
        }
    }
    private fun metric(c:Canvas,label:String,value:String,x:Float,y:Float,width:Float,height:Float,time:Long,index:Int) {
        enter(c,time,180+index*90) { layer ->
            rect(layer,x,y,x+width,y+height,10f,0x18FFFFFF)
            wrapped(layer,label,x+10f,y+15f,10f,muted,false,width-20f,2)
            wrapped(layer,value.ifBlank { "—" },x+10f,y+43f,17f,white,true,width-20f,2)
        }
    }
    private fun listColumn(c:Canvas,label:String,values:List<String>,x:Float,y:Float) {
        text(c,label.uppercase(),x,y,10f,muted,true,153f)
        values.forEachIndexed { i, name -> text(c,(i+1).toString()+". "+name,x,y+19f+i*22f,12f,white,false,153f) }
    }
    private fun nowPlaying(c:Canvas,track:ReplayTrack,time:Long,playing:Boolean) {
        rect(c,15f,571f,345f,622f,13f,0xD0070D20.toInt())
        cover(c,track.song.thumbnailUrl,track.song.title,24f,579f,35f)
        text(c,track.song.title,69f,592f,12f,white,true,228f)
        text(c,track.song.artist,69f,608f,10f,muted,false,228f)
        for(i in 0..4) {
            val h=if(playing) 4f+18f*abs(sin(time/175.0+i*1.3)).toFloat() else 5f
            rect(c,306f+i*6f,596f-h/2,309f+i*6f,596f+h/2,2f,0xFFB0C8FF.toInt())
        }
    }
}

internal suspend fun loadReplayScene(context: Context, summary: ReplaySummary): ReplayScene = coroutineScope {
    val urls = (summary.songRows(5)+summary.artistRows(5)+summary.albumRows(5))
        .mapNotNull { it.artworkUrl }.distinct()
    val artwork = urls.associateWith { url ->
        async(Dispatchers.IO) { withTimeoutOrNull(4_000L) { loadBitmap(context,url) } }
    }.mapValues { it.value.await() }
    ReplayScene(context,summary,artwork)
}
