package hnentries

import android.content.Context
import android.graphics.Canvas
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import co.appreactor.news.R

abstract class HnSwipeHelper(
    private val context: Context,
    @DrawableRes
    swipeLeftIconResId: Int,
) : ItemTouchHelper.SimpleCallback(
    0,
    ItemTouchHelper.LEFT,
) {

    private val swipeLeftIcon = ContextCompat.getDrawable(context, swipeLeftIconResId)!!

    override fun onMove(
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        target: RecyclerView.ViewHolder,
    ): Boolean {
        return false
    }

    override fun onChildDraw(
        c: Canvas,
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        dX: Float,
        dY: Float,
        actionState: Int,
        isCurrentlyActive: Boolean,
    ) {
        val itemView = viewHolder.itemView
        val itemHeight = itemView.bottom - itemView.top

        val iconMargin = context.resources.getDimensionPixelSize(R.dimen.dp_8) * 2

        if (dX < 0) {
            val top = itemView.top + (itemHeight - swipeLeftIcon.intrinsicHeight) / 2

            swipeLeftIcon.setBounds(
                itemView.right - iconMargin - swipeLeftIcon.intrinsicWidth,
                top,
                itemView.right - iconMargin,
                top + swipeLeftIcon.intrinsicHeight,
            )

            swipeLeftIcon.draw(c)
        }

        super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
    }
}