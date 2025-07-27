package hnentries

import android.content.Context
import android.os.Bundle
import android.text.Html
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.graphics.drawable.DrawerArrowDrawable
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.RecyclerView.OnScrollListener
import anim.animateVisibilityChanges
import entries.SwipeHelper
import anim.showSmooth
import co.appreactor.news.R
import co.appreactor.news.databinding.FragmentHnEntriesBinding
import com.google.android.material.navigation.NavigationBarView.OnItemReselectedListener
import conf.ConfRepo
import entries.EntriesFilter
import kotlinx.coroutines.launch
import navigation.openUrl
import org.koin.android.ext.android.get
import org.koin.androidx.viewmodel.ext.android.viewModel
import java.io.File
import java.io.FileWriter
import java.io.IOException
import java.util.regex.Pattern

class HnEntriesFragment : Fragment(), OnItemReselectedListener {

    private val model: HnEntriesModel by viewModel()

    private var total: Int = 0

    private var _binding: FragmentHnEntriesBinding? = null
    private val binding get() = _binding!!


    private val adapter by lazy {
        HnEntriesAdapter(requireActivity()) { item, position -> onListItemClick(item, position) }
            .apply { scrollToTopOnInsert() }
    }

    private val touchHelper: ItemTouchHelper? by lazy { createTouchHelper() }

    private val trackingListener = createTrackingListener()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {

        _binding = FragmentHnEntriesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        initList()
        binding.fab.hide()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                model.state.collect { binding.setState(it) }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()

        _binding = null
    }

    override fun onNavigationItemReselected(item: MenuItem) {
        scrollToTop()
    }

    private fun initList() {
        if (binding.list.adapter == null) {
            binding.list.apply {
                layoutManager = LinearLayoutManager(requireContext())
                adapter = this@HnEntriesFragment.adapter
            }

            touchHelper?.attachToRecyclerView(binding.list)
        }
    }

    private fun FragmentHnEntriesBinding.setState(state: HnEntriesModel.State) {
        animateVisibilityChanges(
            views = listOf(toolbar, progress, message, retry),
            visibleViews = when (state) {
                is HnEntriesModel.State.StartSync -> listOf(toolbar, progress)
                is HnEntriesModel.State.InitialSync -> listOf(toolbar, progress)
                is HnEntriesModel.State.FailedToSync -> listOf(toolbar, retry)
                is HnEntriesModel.State.LoadingCachedEntries -> listOf(toolbar, progress)
                is HnEntriesModel.State.ShowingCachedEntries -> listOf(toolbar)
            },
        )

        updateToolbar(state)

        when (state) {
            is HnEntriesModel.State.StartSync -> {
                total = state.total
                var msg = "Downloading comments"
                msg += "\n Getting ${state.current} of $total"
                message.showSmooth()
                message.text = msg
            }
            is HnEntriesModel.State.InitialSync -> {
                var msg = "Downloading comments"
                msg += "\n Getting ${state.current} of $total"

                message.showSmooth()
                message.text = msg
            }

            is HnEntriesModel.State.FailedToSync -> {
                message.showSmooth()
                message.text =  state.cause
                retry.setOnClickListener { model.onRetry() }
            }

            HnEntriesModel.State.LoadingCachedEntries -> {}

            is HnEntriesModel.State.ShowingCachedEntries -> {

                if (state.entries.isEmpty()) {
                    message.showSmooth()
                    message.text = "EMPTY"
                }

                adapter.submitList(state.entries) { binding.list.scrollToPosition(model.getPosition(adapter.currentList[0].id)) }
                if (adapter.currentList[0].title.isEmpty())
                {
                    binding.fab.setOnClickListener {
                        adapter.currentList[0]
                        get<ConfRepo>().update { it.copy(current_hn_id = (adapter.currentList[0]).parent) }
                        val action = HnEntriesFragmentDirections.actionHnEntriesFragmentSelf()
                        findNavController().navigate(action)
                    }
                }else{
                    binding.fab.setOnClickListener {
                        val action = HnEntriesFragmentDirections.actionHnEntriesFragmentToBookmarksFragment(EntriesFilter.Bookmarked)
                        findNavController().navigate(action)
                    }

                }
                binding.fab.show()

                binding.list.removeOnScrollListener(trackingListener)
            }
        }
    }

    private fun updateToolbar(state: HnEntriesModel.State) {
        binding.toolbar.apply {
            binding.toolbar.apply {
                navigationIcon = DrawerArrowDrawable(context).also { it.progress = 1f }
                setNavigationOnClickListener { findNavController().popBackStack() }
            }

            if (state is HnEntriesModel.State.ShowingCachedEntries) {
                title = "Comments"
            }

            updateSettingsButton()
        }
    }

    private fun updateSettingsButton() {
        binding.toolbar.menu!!.findItem(R.id.settings).setOnMenuItemClickListener {
            findNavController().navigate(HnEntriesFragmentDirections.actionHnEntriesFragmentToSettingsFragment())
            true
        }
    }

    private fun scrollToTop() {
        binding.list.layoutManager?.scrollToPosition(0)
    }

    private fun onListItemClick(item: HnEntriesAdapter.Item, pos: Int) {
        if (item.kidsCount > 0) {
            get<ConfRepo>().update { it.copy(current_hn_id = item.id) }
            model.set(adapter.currentList[0].id, pos)
            val action = HnEntriesFragmentDirections.actionHnEntriesFragmentSelf()
            findNavController().navigate(action)
        }else{
            Toast.makeText(activity, "Item has no kids.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun saveOrAppendTextToFile(text: String) {
        try {
            val externalDir = requireContext().getExternalFilesDir(null)

            if (externalDir == null) {
                Toast.makeText(context, "External storage not available", Toast.LENGTH_SHORT).show()
                return
            }

            val file = File(externalDir, "comments.txt")
            FileWriter(file, true).use { writer ->
                if (file.exists()) {
                    writer.write("\n")
                }
                writer.write(text)
            }

            Toast.makeText(context, "saved comment", Toast.LENGTH_LONG).show()

        } catch (e: IOException) {
            e.printStackTrace()
            Toast.makeText(context, "Error writing to file: ${e.message}",
                Toast.LENGTH_SHORT).show()
        }
    }

    fun extractUrls(text: String): List<String> {
        val urls = mutableListOf<String>()
        val SIMPLE_URL_PATTERN = Pattern.compile(
            "(https?://[^\\s]+|www\\.[^\\s]+|[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}[^\\s]*)",
            Pattern.CASE_INSENSITIVE
        )
        val matcher = SIMPLE_URL_PATTERN.matcher(text)

        while (matcher.find()) {
            var url = matcher.group(1) ?: continue

            if (url.startsWith("www.", ignoreCase = true)) {
                url = "https://$url"
            }

            url = url.trimEnd('.', ',', '!', '?', ';', ')')

            if (!urls.contains(url)) {
                urls.add(url)
            }
        }

        return urls
    }

    fun showUrlSelectionDialog(context: Context, text: String) {
        val urls = extractUrls(text)

        if (urls.isEmpty()) {
            AlertDialog.Builder(context)
                .setTitle("No URLs Found")
                .setMessage("No URLs were found in the provided text.")
                .setPositiveButton("OK") { dialog, _ -> dialog.dismiss() }
                .show()
            return
        }
        val urlArray = urls.toTypedArray()

        AlertDialog.Builder(context)
            .setTitle("Select URL to Open")
            .setItems(urlArray) { dialog, which ->
                val selectedUrl = urls[which]
                openUrl(selectedUrl, true)
                dialog.dismiss()
            }
            .setNegativeButton("Cancel") { dialog, _ -> dialog.dismiss() }
            .show()
    }

    private fun createTouchHelper(): ItemTouchHelper? {
        return ItemTouchHelper(object : SwipeHelper(
            requireContext(),
            R.drawable.ic_baseline_bookmark_add_24,
            R.drawable.ic_baseline_open_in_browser_24,
        ) {
            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val entry = adapter.currentList[viewHolder.bindingAdapterPosition]
                val text = Html.fromHtml(entry.text,Html.FROM_HTML_MODE_COMPACT).toString()
                when (direction) {
                    ItemTouchHelper.LEFT -> {
                        val text = "https://news.ycombinator.com/user?id=${entry.by}\n" +
                                "https://news.ycombinator.com/item?id=${entry.id}\n" +
                                "${text}\n\n";

                        saveOrAppendTextToFile(text)
                        adapter.notifyItemChanged(viewHolder.layoutPosition)
                    }
                    ItemTouchHelper.RIGHT -> {
                        showUrlSelectionDialog(context!!, text)
                        adapter.notifyItemChanged(viewHolder.layoutPosition)

                    }
                }
            }
        })
    }


    private fun createTrackingListener(): OnScrollListener {
        return object : OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {

            }

            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (recyclerView.scrollState == RecyclerView.SCROLL_STATE_IDLE) {
                    return
                }

                val layoutManager = recyclerView.layoutManager as LinearLayoutManager

                if (layoutManager.findFirstVisibleItemPosition() == RecyclerView.NO_POSITION) {
                    return
                }

                if (layoutManager.findLastVisibleItemPosition() == RecyclerView.NO_POSITION) {
                    return
                }
            }
        }
    }

    private fun HnEntriesAdapter.scrollToTopOnInsert() {
        registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onItemRangeInserted(positionStart: Int, itemCount: Int) {
                if (_binding == null) {
                    return
                }

                if (positionStart == 0) {
                    (binding.list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(
                        0,
                        0,
                    )
                }
            }
        })
    }
}
