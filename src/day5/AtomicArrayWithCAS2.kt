@file:Suppress("DuplicatedCode", "UNCHECKED_CAST")

package day5

import java.util.concurrent.atomic.*

// This implementation never stores `null` values.
class AtomicArrayWithCAS2<E : Any>(size: Int, initialValue: E) {
    private val array = AtomicReferenceArray<Any?>(size)

    init {
        // Fill array with the initial value.
        for (i in 0 until size) {
            array[i] = initialValue
        }
    }

    fun get(index: Int): E? {
        return when (val cur = array[index]) {
            is AtomicArrayWithCAS2<*>.CAS2Descriptor -> {
                if (cur.status.get() == Status.SUCCESS) {
                    (if (index == cur.index1) cur.update1 else cur.update2) as E?
                } else {
                    (if (index == cur.index1) cur.expected1 else cur.expected2) as E?
                }
            }
            is AtomicArrayWithCAS2<*>.DCSSDescriptor -> cur.cas2.expected2 as E?
            else -> cur as E?
        }
    }

    fun cas2(
        index1: Int, expected1: E?, update1: E?,
        index2: Int, expected2: E?, update2: E?
    ): Boolean {
        require(index1 != index2) { "The indices should be different" }
        // order indices to avoid circular helping
        if (index1 > index2) {
            return cas2(index2, expected2, update2, index1, expected1, update1)
        }
        val descriptor = CAS2Descriptor(index1, expected1, update1, index2, expected2, update2)
        while (true) {
            when (val cur = array[index1]) {
                is AtomicArrayWithCAS2<*>.CAS2Descriptor -> cur.apply()
                is AtomicArrayWithCAS2<*>.DCSSDescriptor -> cur.apply()
                expected1 -> {
                    if (array.compareAndSet(index1, expected1, descriptor)) {
                        descriptor.apply()
                        return descriptor.status.get() == Status.SUCCESS
                    }
                }
                else -> return false
            }
        }
    }

    private enum class Status {
        UNDECIDED, SUCCESS, FAILED
    }

    private inner class CAS2Descriptor(
        val index1: Int,
        val expected1: E?,
        val update1: E?,
        val index2: Int,
        val expected2: E?,
        val update2: E?
    ) {
        val status = AtomicReference(Status.UNDECIDED)

        fun apply() {
            installSecond()
            complete()
        }

        private fun installSecond() {
            while (status.get() == Status.UNDECIDED) {
                when (val cur = array[index2]) {
                    this -> {
                        status.compareAndSet(Status.UNDECIDED, Status.SUCCESS)
                        return
                    }
                    is AtomicArrayWithCAS2<*>.CAS2Descriptor -> cur.apply()
                    is AtomicArrayWithCAS2<*>.DCSSDescriptor -> cur.apply()
                    expected2 -> {
                        val dcss = DCSSDescriptor(this)
                        if (array.compareAndSet(index2, expected2, dcss)) {
                            dcss.apply()
                        }
                    }
                    else -> {
                        status.compareAndSet(Status.UNDECIDED, Status.FAILED)
                        return
                    }
                }
            }
        }

        private fun complete() {
            if (status.get() == Status.SUCCESS) {
                array.compareAndSet(index1, this, update1)
                array.compareAndSet(index2, this, update2)
            } else {
                array.compareAndSet(index1, this, expected1)
                array.compareAndSet(index2, this, expected2)
            }
        }
    }

    // prevents installing cas2 at index2 after its status is already decided
    private inner class DCSSDescriptor(
        val cas2: CAS2Descriptor
    ) {
        val status = AtomicReference(Status.UNDECIDED)

        fun apply() {
            if (cas2.status.get() == Status.UNDECIDED) {
                status.compareAndSet(Status.UNDECIDED, Status.SUCCESS)
            } else {
                status.compareAndSet(Status.UNDECIDED, Status.FAILED)
            }
            val nextValue = if (status.get() == Status.SUCCESS) cas2 else cas2.expected2
            array.compareAndSet(cas2.index2, this, nextValue)
        }
    }
}