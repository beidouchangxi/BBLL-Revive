package com.xx.blbl.ui.fragment

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentStatePagerAdapter
import androidx.viewpager.widget.ViewPager
import com.google.android.material.tabs.TabLayout
import com.xx.blbl.R

class HomeFragment : Fragment() {

    private val tabs = listOf(
        "推荐" to VideoFeedFragment.FeedType.RECOMMEND,
        "热门" to VideoFeedFragment.FeedType.HOT,
        "排行榜" to VideoFeedFragment.FeedType.RANKING,
        "历史" to VideoFeedFragment.FeedType.HISTORY,
        "稍后再看" to VideoFeedFragment.FeedType.LATER_WATCH
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_home, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val tabLayout = view.findViewById<TabLayout>(R.id.tabLayout)
        val viewPager = view.findViewById<ViewPager>(R.id.viewPager)

        viewPager.adapter = object : FragmentStatePagerAdapter(
            childFragmentManager,
            BEHAVIOR_RESUME_ONLY_CURRENT_FRAGMENT
        ) {
            override fun getCount(): Int = tabs.size
            override fun getItem(position: Int): Fragment = VideoFeedFragment.newInstance(tabs[position].second)
            override fun getPageTitle(position: Int): CharSequence = tabs[position].first
        }
        viewPager.offscreenPageLimit = 2
        tabLayout.setupWithViewPager(viewPager)
    }
}
