package hnentries

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.fragment.app.FragmentActivity
import androidx.recyclerview.widget.ListAdapter
import co.appreactor.news.databinding.ListItemHnEntryBinding

class HnEntriesAdapter(
    private val activity: FragmentActivity,
    private val callback: HnEntriesAdapterCallback,
) : ListAdapter<HnEntriesAdapter.Item, HnEntriesAdapterViewHolder>(HnEntriesAdapterDiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): HnEntriesAdapterViewHolder {
        val binding = ListItemHnEntryBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false,
        )

        return HnEntriesAdapterViewHolder(
            binding = binding,
            callback = callback,
        )
    }

    override fun onBindViewHolder(holder: HnEntriesAdapterViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    data class Item(
        val id: Long,
        val parent: Long,
        val time: Long,
        val title: String,
        val by: String,
        val text: String,
        val kidsCount: Int
    )
}