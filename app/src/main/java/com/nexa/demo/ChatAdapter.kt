package com.nexa.demo

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.text.method.LinkMovementMethod
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.res.ResourcesCompat
import androidx.recyclerview.widget.RecyclerView
import io.noties.markwon.Markwon
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.ext.tables.TableTheme
import io.noties.markwon.linkify.LinkifyPlugin
import java.io.File
import java.util.UUID

data class Message(
    val content: String,
    val type: MessageType,
    val images: List<File> = emptyList(),
    val audio: List<File> = emptyList(),
    var perfData: String = "",
    val sources: List<String> = emptyList(),
    val id: String = UUID.randomUUID().toString()
)

enum class MessageType(val value: Int) {
    USER(0),
    ASSISTANT(1),
    PROFILE(2),
    IMAGES(3);

    companion object {
        fun from(value: Int): MessageType =
            entries.firstOrNull { it.value == value } ?: PROFILE
    }
}

class ChatAdapter(
    private val messages: List<Message>,
    private val onSourceClick: ((String) -> Unit)? = null,
    private val onSaveClick: ((Message) -> Unit)? = null,
    private val onSpeakClick: ((Message) -> Unit)? = null,
    private val onSpeakLongClick: (() -> Unit)? = null
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    var speakingMessageId: String? = null
        private set

    fun setSpeakingMessage(messageId: String?) {
        if (speakingMessageId == messageId) return
        val prevId = speakingMessageId
        speakingMessageId = messageId
        messages.forEachIndexed { index, msg ->
            if (msg.id == prevId || msg.id == messageId) {
                notifyItemChanged(index)
            }
        }
    }

    override fun getItemViewType(position: Int): Int {
        return messages[position].type.value
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (MessageType.from(viewType)) {
            MessageType.USER -> UserViewHolder(inflater.inflate(R.layout.item_user_message, parent, false))
            MessageType.ASSISTANT -> AiViewHolder(
                inflater.inflate(R.layout.item_ai_message, parent, false),
                onSourceClick,
                onSaveClick,
                onSpeakClick,
                onSpeakLongClick
            )
            MessageType.IMAGES -> ImagesViewHolder(inflater.inflate(R.layout.item_image_message, parent, false))
            MessageType.PROFILE -> ProfileViewHolder(inflater.inflate(R.layout.item_profile_message, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val message = messages[position]
        when (holder) {
            is UserViewHolder -> holder.bind(message)
            is AiViewHolder -> holder.bind(message, message.id == speakingMessageId)
            is ImagesViewHolder -> holder.bind(message)
            is ProfileViewHolder -> holder.bind(message)
        }
    }

    override fun getItemCount() = messages.size

    class UserViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvMessage: TextView = itemView.findViewById(R.id.tv_message)
        fun bind(message: Message) {
            tvMessage.text = message.content
        }
    }

    class AiViewHolder(
        itemView: View,
        private val onSourceClick: ((String) -> Unit)?,
        private val onSaveClick: ((Message) -> Unit)?,
        private val onSpeakClick: ((Message) -> Unit)?,
        private val onSpeakLongClick: (() -> Unit)?
    ) : RecyclerView.ViewHolder(itemView) {
        private val tvMessage: TextView = itemView.findViewById(R.id.tv_message)
        private val llSources: LinearLayout = itemView.findViewById(R.id.ll_sources)
        private val btnCopy: View = itemView.findViewById(R.id.btn_msg_copy)
        private val tvCopy: TextView = itemView.findViewById(R.id.tv_msg_copy)
        private val btnSave: View = itemView.findViewById(R.id.btn_msg_save)
        private val tvSave: TextView = itemView.findViewById(R.id.tv_msg_save)
        private val btnSpeak: View = itemView.findViewById(R.id.btn_msg_speak)
        private val tvSpeak: TextView = itemView.findViewById(R.id.tv_msg_speak)

        private val markwon: Markwon

        init {
            val density = itemView.resources.displayMetrics.density
            val tableTheme = TableTheme.Builder()
                .tableBorderColor(Color.parseColor("#1F2430"))
                .tableBorderWidth(density.toInt().coerceAtLeast(1))
                .tableCellPadding((10 * density).toInt())
                .tableHeaderRowBackgroundColor(Color.parseColor("#171B24"))
                .tableEvenRowBackgroundColor(Color.parseColor("#111319"))
                .tableOddRowBackgroundColor(Color.parseColor("#0D0E12"))
                .build()

            markwon = Markwon.builder(itemView.context)
                .usePlugin(StrikethroughPlugin.create())
                .usePlugin(TablePlugin.create(tableTheme))
                .usePlugin(LinkifyPlugin.create())
                .build()
        }

        fun bind(message: Message, isSpeaking: Boolean) {
            val clean = message.content.trim()
            markwon.setMarkdown(tvMessage, clean)
            tvMessage.movementMethod = LinkMovementMethod.getInstance()

            // Source Citations
            llSources.removeAllViews()
            if (message.sources.isNotEmpty()) {
                llSources.visibility = View.VISIBLE
                val density = itemView.resources.displayMetrics.density
                for (sourceRelPath in message.sources.take(3)) {
                    val pill = LinearLayout(itemView.context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = android.view.Gravity.CENTER_VERTICAL
                        setBackgroundResource(R.drawable.bg_obsidian_pill_surface)
                        setPadding((12 * density).toInt(), (6 * density).toInt(), (12 * density).toInt(), (6 * density).toInt())
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).also { it.bottomMargin = (6 * density).toInt() }
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { onSourceClick?.invoke(sourceRelPath) }
                    }
                    val icon = ImageView(itemView.context).apply {
                        setImageResource(R.drawable.ic_sym_location_on)
                        imageTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#06B6D4"))
                        layoutParams = LinearLayout.LayoutParams((14 * density).toInt(), (14 * density).toInt()).also {
                            it.marginEnd = (6 * density).toInt()
                        }
                    }
                    val label = TextView(itemView.context).apply {
                        text = "Source: $sourceRelPath"
                        setTextColor(Color.parseColor("#9CA3AF"))
                        textSize = 11f
                        typeface = ResourcesCompat.getFont(itemView.context, R.font.doto_medium)
                    }
                    pill.addView(icon)
                    pill.addView(label)
                    llSources.addView(pill)
                }
            } else {
                llSources.visibility = View.GONE
            }

            // Copy action
            tvCopy.text = "Copy"
            tvCopy.setTextColor(Color.parseColor("#9CA3AF"))
            btnCopy.setOnClickListener {
                val cm = itemView.context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Swasthpass AI", clean))
                tvCopy.text = "Copied"
                tvCopy.setTextColor(Color.parseColor("#10B981"))
                btnCopy.postDelayed({
                    tvCopy.text = "Copy"
                    tvCopy.setTextColor(Color.parseColor("#9CA3AF"))
                }, 1500)
            }

            // Save to Vault action
            tvSave.text = "Save to Vault"
            tvSave.setTextColor(Color.parseColor("#9CA3AF"))
            btnSave.setOnClickListener {
                onSaveClick?.invoke(message)
                tvSave.text = "Saved"
                tvSave.setTextColor(Color.parseColor("#10B981"))
                btnSave.postDelayed({
                    tvSave.text = "Save to Vault"
                    tvSave.setTextColor(Color.parseColor("#9CA3AF"))
                }, 1500)
            }

            // Offline TTS Speak action
            if (isSpeaking) {
                tvSpeak.text = "Speaking"
                tvSpeak.setTextColor(Color.parseColor("#10B981"))
            } else {
                tvSpeak.text = "Speak"
                tvSpeak.setTextColor(Color.parseColor("#9CA3AF"))
            }
            btnSpeak.setOnClickListener {
                onSpeakClick?.invoke(message)
            }
            btnSpeak.setOnLongClickListener {
                onSpeakLongClick?.invoke()
                true
            }

            if (message.perfData.isNotBlank()) {
                itemView.setOnLongClickListener {
                    Toast.makeText(itemView.context, message.perfData, Toast.LENGTH_LONG).show()
                    true
                }
            } else {
                itemView.setOnLongClickListener(null)
            }
        }
    }

    class ProfileViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvMessage: TextView = itemView.findViewById(R.id.tv_message)
        fun bind(message: Message) {
            tvMessage.text = message.content
        }
    }

    class ImagesViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val imageContainer: LinearLayout = itemView.findViewById(R.id.image_container)
        fun bind(message: Message) {
            imageContainer.removeAllViews()
            val context = itemView.context
            for (file in message.images) {
                val item = LayoutInflater.from(context)
                    .inflate(R.layout.item_image_item_message, imageContainer, false)
                val ivImage = item.findViewById<ImageView>(R.id.iv_image)
                ivImage.setImageURI(Uri.fromFile(file))
                imageContainer.addView(item)
            }
        }
    }
}
