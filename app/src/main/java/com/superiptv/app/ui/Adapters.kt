package com.superiptv.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.superiptv.app.R
import com.superiptv.app.core.EpgNowNext
import com.superiptv.app.core.MediaItem
import com.superiptv.app.core.MediaKind
import kotlinx.coroutines.Job

data class ChipItem(val id: Long, val label: String)

/** Horizontal selectable category chips (Todos / Favoritos / Recientes / provider categories). */
class CategoryAdapter(private val onSelect: (Long) -> Unit) : RecyclerView.Adapter<CategoryAdapter.VH>() {
    private val items = ArrayList<ChipItem>()
    private var selectedId: Long = -1

    init {
        setHasStableIds(true)
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val text: TextView = view as TextView
    }

    fun submit(newItems: List<ChipItem>, newSelectedId: Long) {
        items.clear()
        items.addAll(newItems)
        selectedId = newSelectedId
        @Suppress("NotifyDataSetChanged")
        notifyDataSetChanged()
    }

    fun select(id: Long) {
        if (selectedId == id) return
        val old = items.indexOfFirst { it.id == selectedId }
        selectedId = id
        val new = items.indexOfFirst { it.id == id }
        if (old >= 0) notifyItemChanged(old)
        if (new >= 0) notifyItemChanged(new)
    }

    override fun getItemCount(): Int = items.size
    override fun getItemId(position: Int): Long = items[position].id

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_chip, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.text.text = item.label
        holder.text.isSelected = item.id == selectedId
        holder.text.setOnClickListener { onSelect(item.id) }
    }
}

/** Grid of live channels with lightweight now-playing text updates. */
class ChannelAdapter(
    private val showNumbers: () -> Boolean,
    private val onClick: (MediaItem) -> Unit,
    private val onLongClick: (MediaItem) -> Unit,
) : RecyclerView.Adapter<ChannelAdapter.VH>() {

    private val items = ArrayList<MediaItem>()
    private var programs: Map<String, EpgNowNext> = emptyMap()

    init {
        setHasStableIds(true)
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val logo: RemoteImageView = view.findViewById(R.id.channelLogo)
        val number: TextView = view.findViewById(R.id.channelNumber)
        val name: TextView = view.findViewById(R.id.channelName)
        val now: TextView = view.findViewById(R.id.channelNow)
        val fav: ImageView = view.findViewById(R.id.channelFav)
    }

    fun submit(newItems: List<MediaItem>, newPrograms: Map<String, EpgNowNext>) {
        items.clear()
        items.addAll(newItems)
        programs = newPrograms
        @Suppress("NotifyDataSetChanged")
        notifyDataSetChanged()
    }

    fun updatePrograms(newPrograms: Map<String, EpgNowNext>) {
        programs = newPrograms
        if (items.isNotEmpty()) notifyItemRangeChanged(0, items.size, PAYLOAD_PROGRAMS)
    }

    /** Appends a page of channels without rebinding the ones already on screen. */
    fun append(more: List<MediaItem>, mergedPrograms: Map<String, EpgNowNext>) {
        if (more.isEmpty()) return
        val start = items.size
        items.addAll(more)
        programs = mergedPrograms
        notifyItemRangeInserted(start, more.size)
    }

    fun updateFavorite(mediaId: Long, favorite: Boolean) {
        val idx = items.indexOfFirst { it.id == mediaId }
        if (idx < 0) return
        items[idx] = items[idx].copy(favorite = favorite)
        notifyItemChanged(idx, PAYLOAD_FAV)
    }

    fun itemsSnapshot(): List<MediaItem> = items.toList()

    override fun getItemCount(): Int = items.size
    override fun getItemId(position: Int): Long = items[position].id

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_channel, parent, false)
        val holder = VH(v)
        v.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) items.getOrNull(pos)?.let(onClick)
        }
        v.setOnLongClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) {
                items.getOrNull(pos)?.let(onLongClick)
                true
            } else false
        }
        return holder
    }

    override fun onBindViewHolder(holder: VH, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty()) {
            val item = items[position]
            if (PAYLOAD_PROGRAMS in payloads) bindProgram(holder, item)
            if (PAYLOAD_FAV in payloads) holder.fav.showIf(item.favorite)
            return
        }
        super.onBindViewHolder(holder, position, payloads)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.logo.setSource(item.logo, item.name)
        holder.name.text = item.name
        val hasNumber = showNumbers() && item.channelNumber > 0
        holder.number.showIf(hasNumber)
        if (hasNumber) holder.number.text = "CANAL ${item.channelNumber}"
        holder.fav.showIf(item.favorite)
        bindProgram(holder, item)
    }

    private fun bindProgram(holder: VH, item: MediaItem) {
        val now = if (item.epgId.isNotEmpty()) programs[item.epgId]?.now else null
        if (now != null) {
            holder.now.text = now.title
            holder.now.show()
        } else {
            holder.now.hide()
        }
    }

    companion object {
        private const val PAYLOAD_PROGRAMS = "programs"
        private const val PAYLOAD_FAV = "fav"
    }
}

/** Poster grid for movies or series. */
class PosterAdapter(private val onClick: (MediaItem) -> Unit) :
    RecyclerView.Adapter<PosterAdapter.VH>() {

    private val items = ArrayList<MediaItem>()

    init {
        setHasStableIds(true)
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val image: RemoteImageView = view.findViewById(R.id.posterImage)
        val title: TextView = view.findViewById(R.id.posterTitle)
        val meta: TextView = view.findViewById(R.id.posterMeta)
    }

    fun submit(newItems: List<MediaItem>) {
        items.clear()
        items.addAll(newItems)
        @Suppress("NotifyDataSetChanged")
        notifyDataSetChanged()
    }

    /** Appends a page of posters while keeping existing rows untouched. */
    fun append(more: List<MediaItem>) {
        if (more.isEmpty()) return
        val start = items.size
        items.addAll(more)
        notifyItemRangeInserted(start, more.size)
    }

    override fun getItemCount(): Int = items.size
    override fun getItemId(position: Int): Long = items[position].id

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_poster, parent, false)
        val holder = VH(v)
        v.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) items.getOrNull(pos)?.let(onClick)
        }
        return holder
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.image.setSource(item.logo, item.name)
        holder.title.text = item.name
        val parts = ArrayList<String>(3)
        if (item.year.isNotBlank()) parts.add(item.year)
        if (item.rating.isNotBlank()) parts.add("★ ${item.rating}")
        if (item.genre.isNotBlank()) parts.add(item.genre.split(',').first().trim())
        if (parts.isEmpty()) parts.add(if (item.kind == MediaKind.MOVIE) "Película" else "Serie")
        holder.meta.text = parts.joinToString(" · ")
    }
}

/** Vertical list of search results across live / movies / series. */
class SearchAdapter(private val onClick: (MediaItem) -> Unit) : RecyclerView.Adapter<SearchAdapter.VH>() {
    private val items = ArrayList<MediaItem>()

    init {
        setHasStableIds(true)
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val image: RemoteImageView = view.findViewById(R.id.searchImage)
        val title: TextView = view.findViewById(R.id.searchTitle)
        val subtitle: TextView = view.findViewById(R.id.searchSubtitle)
        val badge: TextView = view.findViewById(R.id.searchBadge)
    }

    fun submit(newItems: List<MediaItem>) {
        items.clear()
        items.addAll(newItems)
        @Suppress("NotifyDataSetChanged")
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size
    override fun getItemId(position: Int): Long = items[position].id

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_search_result, parent, false)
        val holder = VH(v)
        v.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) items.getOrNull(pos)?.let(onClick)
        }
        return holder
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.image.setSource(item.logo, item.name)
        holder.title.text = item.name
        val ctx = holder.itemView.context
        when (item.kind) {
            MediaKind.LIVE -> {
                holder.badge.text = "TV"
                holder.badge.setTextColor(0xFF2DD4BF.toInt())
                holder.badge.setBackgroundResource(R.drawable.bg_badge)
                val num = if (item.channelNumber > 0) "Canal ${item.channelNumber}" else "Televisión"
                holder.subtitle.text = if (item.favorite) "$num · ★ Favorito" else num
            }
            MediaKind.MOVIE -> {
                holder.badge.text = "PELÍCULA"
                holder.badge.setTextColor(0xFFFBBF24.toInt())
                holder.badge.setBackgroundResource(R.drawable.bg_badge_gold)
                val meta = item.metaLine()
                holder.subtitle.text = meta.ifEmpty { "Película" }
            }
            else -> {
                holder.badge.text = "SERIE"
                holder.badge.setTextColor(0xFF93C5FD.toInt())
                holder.badge.setBackgroundResource(R.drawable.bg_badge_neutral)
                val meta = item.metaLine()
                holder.subtitle.text = meta.ifEmpty { "Serie" }
            }
        }
        holder.itemView.contentDescription = "${holder.badge.text}: ${item.name}"
        @Suppress("UNUSED_VARIABLE") val unused = ctx
    }
}

/** Compact channel list used by the in-player side panel. */
class PlayerChannelAdapter(
    private val showNumbers: () -> Boolean,
    private val onPick: (MediaItem) -> Unit,
) : RecyclerView.Adapter<PlayerChannelAdapter.VH>() {
    private val items = ArrayList<MediaItem>()
    private var currentId = -1L

    init {
        setHasStableIds(true)
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val logo: RemoteImageView = view.findViewById(R.id.panelLogo)
        val name: TextView = view.findViewById(R.id.panelChannelName)
        val number: TextView = view.findViewById(R.id.panelChannelNum)
        val dot: View = view.findViewById(R.id.panelNowDot)
    }

    fun submit(newItems: List<MediaItem>, newCurrentId: Long) {
        items.clear()
        items.addAll(newItems)
        currentId = newCurrentId
        @Suppress("NotifyDataSetChanged")
        notifyDataSetChanged()
    }

    fun setCurrent(newCurrentId: Long) {
        val old = items.indexOfFirst { it.id == currentId }
        currentId = newCurrentId
        val new = items.indexOfFirst { it.id == newCurrentId }
        if (old >= 0) notifyItemChanged(old)
        if (new >= 0) notifyItemChanged(new)
    }

    override fun getItemCount(): Int = items.size
    override fun getItemId(position: Int): Long = items[position].id

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_player_channel, parent, false)
        val holder = VH(v)
        v.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) items.getOrNull(pos)?.let(onPick)
        }
        return holder
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.logo.setSource(item.logo, item.name)
        holder.name.text = item.name
        holder.number.text = if (showNumbers() && item.channelNumber > 0) "Canal ${item.channelNumber}" else ""
        holder.number.showIf(holder.number.text.isNotEmpty())
        holder.dot.showIf(item.id == currentId)
        holder.itemView.isSelected = item.id == currentId
    }
}
