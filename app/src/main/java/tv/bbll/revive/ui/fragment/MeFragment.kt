package tv.bbll.revive.ui.fragment

import android.os.Bundle
import android.util.SparseArray
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.AppCompatImageView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentStatePagerAdapter
import androidx.viewpager.widget.ViewPager
import com.bumptech.glide.Glide
import com.bumptech.glide.request.RequestOptions
import com.google.android.material.tabs.TabLayout
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.ui.MainActivity
import org.koin.android.ext.android.inject

class MeFragment : Fragment(), tv.bbll.revive.ui.view.Refreshable {

    private lateinit var viewPager: ViewPager

    private val appState: AppState by inject()

    private val tabs = listOf(
        "历史" to VideoFeedFragment.FeedType.HISTORY,
        "收藏" to VideoFeedFragment.FeedType.FAVORITE,
        "追番" to VideoFeedFragment.FeedType.FOLLOWING_BANGUMI,
        "追剧" to VideoFeedFragment.FeedType.FOLLOWING_CINEMA,
        "稍后观看" to VideoFeedFragment.FeedType.LATER_WATCH
    )

    private val registeredFragments = SparseArray<VideoFeedFragment>()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_me, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val avatarIv = view.findViewById<AppCompatImageView>(R.id.image_avatar)
        val tabLayout = view.findViewById<TabLayout>(R.id.tabLayout)
        viewPager = view.findViewById(R.id.viewPager)

        val avatarUrl = when {
            appState.avatar.startsWith("//") -> "https:${appState.avatar}"
            appState.avatar.startsWith("http://") -> appState.avatar.replaceFirst("http://", "https://")
            else -> appState.avatar
        }
        if (avatarUrl.isNotEmpty()) {
            Glide.with(this)
                .load(avatarUrl)
                .apply(RequestOptions.circleCropTransform())
                .placeholder(R.mipmap.default_avatar)
                .into(avatarIv)
        } else {
            avatarIv.setImageResource(R.mipmap.default_avatar)
        }
        avatarIv.setOnClickListener {
            (activity as? MainActivity)?.openUserInfoOrSignIn()
        }

        viewPager.adapter = object : FragmentStatePagerAdapter(
            childFragmentManager,
            BEHAVIOR_RESUME_ONLY_CURRENT_FRAGMENT
        ) {
            override fun getCount(): Int = tabs.size
            override fun getItem(position: Int): Fragment = VideoFeedFragment.newInstance(tabs[position].second)
            override fun getPageTitle(position: Int): CharSequence = tabs[position].first

            override fun instantiateItem(container: ViewGroup, position: Int): Any {
                val f = super.instantiateItem(container, position) as VideoFeedFragment
                registeredFragments.put(position, f)
                return f
            }

            override fun destroyItem(container: ViewGroup, position: Int, `object`: Any) {
                registeredFragments.remove(position)
                super.destroyItem(container, position, `object`)
            }
        }
        viewPager.offscreenPageLimit = 2
        tabLayout.setupWithViewPager(viewPager)
        val initialTab = arguments?.getInt(ARG_INITIAL_TAB, 0) ?: 0
        if (initialTab in tabs.indices) {
            viewPager.currentItem = initialTab
        }
        tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {}
            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {
                refreshCurrentPage()
            }
        })
    }

    override fun refreshCurrentPage() {
        if (!isAdded || !::viewPager.isInitialized) return
        registeredFragments.get(viewPager.currentItem)?.refresh()
    }

    companion object {
        private const val ARG_INITIAL_TAB = "initial_tab"

        fun newInstance(initialTab: Int = 0): MeFragment = MeFragment().apply {
            arguments = Bundle().apply { putInt(ARG_INITIAL_TAB, initialTab) }
        }
    }
}
