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

class CategoryFragment : Fragment() {

    private val zones = listOf(
        "全站" to 0,
        "动画" to 1,
        "音乐" to 3,
        "舞蹈" to 129,
        "游戏" to 4,
        "知识" to 36,
        "科技" to 188,
        "运动" to 234,
        "汽车" to 223,
        "生活" to 160,
        "美食" to 211,
        "动物圈" to 217,
        "鬼畜" to 119,
        "时尚" to 155,
        "娱乐" to 5,
        "影视" to 181
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_category, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val tabLayout = view.findViewById<TabLayout>(R.id.tabLayout)
        val viewPager = view.findViewById<ViewPager>(R.id.viewPager)

        viewPager.adapter = object : FragmentStatePagerAdapter(
            childFragmentManager,
            BEHAVIOR_RESUME_ONLY_CURRENT_FRAGMENT
        ) {
            override fun getCount(): Int = zones.size
            override fun getItem(position: Int): Fragment =
                VideoFeedFragment.newInstance(VideoFeedFragment.FeedType.RANKING, zones[position].second)

            override fun getPageTitle(position: Int): CharSequence = zones[position].first
        }
        viewPager.offscreenPageLimit = 1
        tabLayout.setupWithViewPager(viewPager)
    }
}
