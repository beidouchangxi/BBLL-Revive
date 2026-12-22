package com.xx.blbl.ui.fragment

import android.graphics.Color
import android.os.Bundle
import android.text.Html
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.xx.blbl.R
import com.xx.blbl.model.search.HotWordModel
import com.xx.blbl.model.search.SearchType
import com.xx.blbl.network.NetResultCallback
import com.xx.blbl.network.NetworkManager
import com.xx.blbl.network.response.BaseResponse
import com.xx.blbl.network.response.HotWordWrapper
import com.xx.blbl.network.response.SearchResponseWrapper
import com.xx.blbl.ui.MainActivity
import com.xx.blbl.ui.adapter.MediaCardItem
import com.xx.blbl.ui.adapter.VideoGridAdapter
import com.xx.blbl.ui.view.keyboard.KeyboardView
import org.koin.android.ext.android.inject

class SearchFragment : Fragment() {

    private val networkManager: NetworkManager by inject()

    private lateinit var editText: EditText
    private lateinit var keyboardView: KeyboardView
    private lateinit var hotRecyclerView: RecyclerView
    private lateinit var resultContainer: View
    private lateinit var resultRecyclerView: RecyclerView
    private lateinit var resultAdapter: VideoGridAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_search_new, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        editText = view.findViewById(R.id.edit_text)
        keyboardView = view.findViewById(R.id.view_keyboard)
        hotRecyclerView = view.findViewById(R.id.recycler_view_end)
        resultContainer = view.findViewById(R.id.view_search_result)

        hotRecyclerView.layoutManager = LinearLayoutManager(requireContext())

        // Reuse view_search_result container with a 4-column RecyclerView for search results
        val pagerHolder = view.findViewById<ViewGroup>(R.id.view_search_result)
        resultRecyclerView = RecyclerView(requireContext()).apply {
            layoutManager = GridLayoutManager(requireContext(), 4)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setPadding(16, 100, 16, 32)
            clipToPadding = false
        }
        resultAdapter = VideoGridAdapter { item ->
            (activity as? MainActivity)?.openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName)
        }
        resultRecyclerView.adapter = resultAdapter
        pagerHolder.addView(resultRecyclerView)

        keyboardView.onKeyInput = { ch ->
            editText.append(ch)
        }
        keyboardView.onBackspace = {
            val s = editText.text.toString()
            if (s.isNotEmpty()) editText.setText(s.dropLast(1))
        }
        keyboardView.onClear = {
            editText.setText("")
            resultContainer.visibility = View.GONE
            keyboardView.visibility = View.VISIBLE
            hotRecyclerView.visibility = View.VISIBLE
        }
        keyboardView.onSearch = {
            performSearch(editText.text.toString().trim())
        }

        editText.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                performSearch(editText.text.toString().trim())
                true
            } else false
        }

        loadHotWords()
    }

    private fun loadHotWords() {
        networkManager.getSearchHotWord(object : NetResultCallback<HotWordWrapper> {
            override fun onResponse(response: HotWordWrapper?) {
                if (!isAdded) return
                val list = response?.list.orEmpty()
                hotRecyclerView.adapter = HotWordAdapter(list) { word ->
                    editText.setText(word.keyword)
                    performSearch(word.keyword)
                }
            }

            override fun onFailure(th: Throwable?) {}
        })
    }

    private fun performSearch(keyword: String) {
        if (keyword.isEmpty()) return
        networkManager.searchByType(SearchType.Video, keyword, 1, "totalrank", object : NetResultCallback<BaseResponse<SearchResponseWrapper>> {
            override fun onResponse(response: BaseResponse<SearchResponseWrapper>?) {
                if (!isAdded) return
                val items = response?.data?.result.orEmpty().map { s ->
                    val cleanTitle = Html.fromHtml(s.title.orEmpty(), Html.FROM_HTML_MODE_LEGACY).toString()
                    MediaCardItem(
                        title = cleanTitle,
                        coverUrl = s.pic.orEmpty(),
                        upName = s.author.orEmpty(),
                        pubTimeText = VideoGridAdapter.formatRelativeTime(s.pubdate),
                        playCountText = VideoGridAdapter.formatCount(s.play),
                        danmakuText = VideoGridAdapter.formatCount(s.video_review),
                        durationText = s.duration.orEmpty(),
                        bvid = s.bvid.orEmpty(),
                        aid = s.aid
                    )
                }
                keyboardView.visibility = View.GONE
                hotRecyclerView.visibility = View.GONE
                resultContainer.visibility = View.VISIBLE
                resultAdapter.submitList(items, false)
            }

            override fun onFailure(th: Throwable?) {
                if (!isAdded) return
                Toast.makeText(requireContext(), "搜索失败: ${th?.message}", Toast.LENGTH_SHORT).show()
            }
        })
    }

    private class HotWordAdapter(
        private val items: List<HotWordModel>,
        private val onClick: (HotWordModel) -> Unit
    ) : RecyclerView.Adapter<HotWordAdapter.VH>() {
        class VH(val tv: TextView) : RecyclerView.ViewHolder(tv)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val tv = TextView(parent.context).apply {
                textSize = 18f
                setTextColor(Color.WHITE)
                setPadding(24, 18, 24, 18)
                isFocusable = true
                isClickable = true
                setBackgroundResource(R.drawable.cell_background)
                layoutParams = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    RecyclerView.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 6, 0, 6) }
            }
            return VH(tv)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.tv.text = "${position + 1}. ${item.show_name.ifEmpty { item.keyword }}"
            holder.tv.setOnClickListener { onClick(item) }
        }

        override fun getItemCount(): Int = items.size
    }
}
