package com.tom2048.auto

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class Direction(val label: String) {
    UP("LÊN"),
    DOWN("XUỐNG"),
    LEFT("TRÁI"),
    RIGHT("PHẢI")
}

/**
 * Fast 64-bit bitboard Expectimax solver for 2048.
 * Each cell stores exponent e (0 = empty, 1 = 2, 2 = 4, ..., 11 = 2048).
 */
object ExpectimaxSolver {

    private val rowLeftTable = IntArray(65536)
    private val rowRightTable = IntArray(65536)
    private val colUpTable = LongArray(65536)
    private val colDownTable = LongArray(65536)
    private val heurScoreTable = DoubleArray(65536)

    init {
        initTables()
    }

    private fun initTables() {
        for (row in 0 until 65536) {
            val line = intArrayOf(
                row and 0xF,
                (row ushr 4) and 0xF,
                (row ushr 8) and 0xF,
                (row ushr 12) and 0xF
            )

            // Heuristic for this row (monotonicity, smoothness, empty, merges)
            var sum = 0.0
            var empty = 0
            var merges = 0
            var prev = 0
            var counter = 0
            for (i in 0 until 4) {
                val rank = line[i]
                sum += Math.pow(rank.toDouble(), 3.5)
                if (rank == 0) {
                    empty++
                } else {
                    if (prev == rank) {
                        counter++
                    } else if (counter > 0) {
                        merges += 1 + counter
                        counter = 0
                    }
                    prev = rank
                }
            }
            if (counter > 0) merges += 1 + counter

            var monoLeft = 0.0
            var monoRight = 0.0
            for (i in 1 until 4) {
                val a = Math.pow(line[i - 1].toDouble(), 4.0)
                val b = Math.pow(line[i].toDouble(), 4.0)
                if (line[i - 1] > line[i]) {
                    monoLeft += a - b
                } else {
                    monoRight += b - a
                }
            }

            heurScoreTable[row] = 200.0 +
                270.0 * empty +
                700.0 * merges -
                47.0 * min(monoLeft, monoRight) -
                11.0 * sum

            // Slide left
            val slid = slideLeft(line)
            val result = slid[0] or (slid[1] shl 4) or (slid[2] shl 8) or (slid[3] shl 12)
            val revRow = reverseRow(row)
            val revResult = reverseRow(result)

            rowLeftTable[row] = result xor row
            rowRightTable[revRow] = revResult xor revRow
            colUpTable[row] = unpackCol(result) xor unpackCol(row)
            colDownTable[revRow] = unpackCol(revResult) xor unpackCol(revRow)
        }
    }

    private fun slideLeft(line: IntArray): IntArray {
        val res = intArrayOf(line[0], line[1], line[2], line[3])
        var i = 0
        while (i < 3) {
            var j = i + 1
            while (j < 4 && res[j] == 0) j++
            if (j == 4) break
            if (res[i] == 0) {
                res[i] = res[j]
                res[j] = 0
                continue
            } else if (res[i] == res[j]) {
                if (res[i] < 15) res[i]++
                res[j] = 0
            }
            i++
        }
        return res
    }

    private fun reverseRow(row: Int): Int {
        return ((row ushr 12) and 0xF) or
            (((row ushr 8) and 0xF) shl 4) or
            (((row ushr 4) and 0xF) shl 8) or
            ((row and 0xF) shl 12)
    }

    private fun unpackCol(row: Int): Long {
        val a = (row and 0xF).toLong()
        val b = ((row ushr 4) and 0xF).toLong()
        val c = ((row ushr 8) and 0xF).toLong()
        val d = ((row ushr 12) and 0xF).toLong()
        return a or (b shl 16) or (c shl 32) or (d shl 48)
    }

    private fun transpose(board: Long): Long {
        val a1 = board and 0xF0F00F0FF0F00F0FL
        val a2 = board and 0x0000F0F00000F0F0L
        val a3 = board and 0x0F0F00000F0F0000L
        val a = a1 or (a2 shl 12) or (a3 ushr 12)
        val b1 = a and 0xFF00FF0000FF00FFL
        val b2 = a and 0x00FF00FF00000000L
        val b3 = a and 0x00000000FF00FF00L
        return b1 or (b2 ushr 24) or (b3 shl 24)
    }

    private fun moveLeft(board: Long): Long {
        var ret = board
        ret = ret xor rowLeftTable[(board and 0xFFFFL).toInt()].toLong()
        ret = ret xor (rowLeftTable[((board ushr 16) and 0xFFFFL).toInt()].toLong() shl 16)
        ret = ret xor (rowLeftTable[((board ushr 32) and 0xFFFFL).toInt()].toLong() shl 32)
        ret = ret xor (rowLeftTable[((board ushr 48) and 0xFFFFL).toInt()].toLong() shl 48)
        return ret
    }

    private fun moveRight(board: Long): Long {
        var ret = board
        ret = ret xor rowRightTable[(board and 0xFFFFL).toInt()].toLong()
        ret = ret xor (rowRightTable[((board ushr 16) and 0xFFFFL).toInt()].toLong() shl 16)
        ret = ret xor (rowRightTable[((board ushr 32) and 0xFFFFL).toInt()].toLong() shl 32)
        ret = ret xor (rowRightTable[((board ushr 48) and 0xFFFFL).toInt()].toLong() shl 48)
        return ret
    }

    private fun moveUp(board: Long): Long {
        val t = transpose(board)
        var ret = board
        ret = ret xor colUpTable[(t and 0xFFFFL).toInt()]
        ret = ret xor (colUpTable[((t ushr 16) and 0xFFFFL).toInt()] shl 4)
        ret = ret xor (colUpTable[((t ushr 32) and 0xFFFFL).toInt()] shl 8)
        ret = ret xor (colUpTable[((t ushr 48) and 0xFFFFL).toInt()] shl 12)
        return ret
    }

    private fun moveDown(board: Long): Long {
        val t = transpose(board)
        var ret = board
        ret = ret xor colDownTable[(t and 0xFFFFL).toInt()]
        ret = ret xor (colDownTable[((t ushr 16) and 0xFFFFL).toInt()] shl 4)
        ret = ret xor (colDownTable[((t ushr 32) and 0xFFFFL).toInt()] shl 8)
        ret = ret xor (colDownTable[((t ushr 48) and 0xFFFFL).toInt()] shl 12)
        return ret
    }

    private fun executeMove(board: Long, dir: Direction): Long {
        return when (dir) {
            Direction.UP -> moveUp(board)
            Direction.DOWN -> moveDown(board)
            Direction.LEFT -> moveLeft(board)
            Direction.RIGHT -> moveRight(board)
        }
    }

    private fun countEmpty(board: Long): Int {
        var x = board
        x = x or ((x ushr 2) and 0x3333333333333333L)
        x = x or (x ushr 1)
        x = x.inv() and 0x1111111111111111L
        x += x ushr 32
        x += x ushr 16
        x += x ushr 8
        x += x ushr 4
        return (x and 0xFL).toInt()
    }

    private fun evaluate(board: Long): Double {
        val t = transpose(board)
        return heurScoreTable[(board and 0xFFFFL).toInt()] +
            heurScoreTable[((board ushr 16) and 0xFFFFL).toInt()] +
            heurScoreTable[((board ushr 32) and 0xFFFFL).toInt()] +
            heurScoreTable[((board ushr 48) and 0xFFFFL).toInt()] +
            heurScoreTable[(t and 0xFFFFL).toInt()] +
            heurScoreTable[((t ushr 16) and 0xFFFFL).toInt()] +
            heurScoreTable[((t ushr 32) and 0xFFFFL).toInt()] +
            heurScoreTable[((t ushr 48) and 0xFFFFL).toInt()]
    }

    private fun expectimax(board: Long, depth: Int, isPlayerTurn: Boolean, prob: Double): Double {
        if (depth == 0 || prob < 0.0025) {
            return evaluate(board)
        }

        if (isPlayerTurn) {
            var best = 0.0
            var moved = false
            for (dir in Direction.entries) {
                val next = executeMove(board, dir)
                if (next != board) {
                    moved = true
                    best = max(best, expectimax(next, depth - 1, false, prob))
                }
            }
            return if (moved) best else 0.0
        } else {
            val empty = countEmpty(board)
            if (empty == 0) return evaluate(board)
            val stepProb = prob / empty
            var sum = 0.0
            var tmp = board
            var tile = 1L
            while (tile != 0L) {
                if ((tmp and 0xFL) == 0L) {
                    sum += expectimax(board or tile, depth - 1, true, stepProb * 0.9) * 0.9
                    sum += expectimax(board or (tile shl 1), depth - 1, true, stepProb * 0.1) * 0.1
                }
                tmp = tmp ushr 4
                tile = tile shl 4
            }
            return sum / empty
        }
    }

    fun fromArray(grid: IntArray): Long {
        var board = 0L
        for (i in 0 until 16) {
            val v = grid[i]
            val exp = if (v <= 0) 0 else Integer.numberOfTrailingZeros(v).coerceIn(1, 15)
            board = board or (exp.toLong() shl (i * 4))
        }
        return board
    }

    fun bestMove(grid: IntArray, exclude: Direction? = null): Direction? {
        val board = fromArray(grid)
        val empty = countEmpty(board)
        val depth = when {
            empty <= 3 -> 4
            empty <= 7 -> 3
            else -> 2
        }

        var bestDir: Direction? = null
        var bestScore = -1.0

        for (dir in Direction.entries) {
            if (dir == exclude) continue
            val next = executeMove(board, dir)
            if (next != board) {
                val score = expectimax(next, depth * 2 - 1, false, 1.0)
                if (score > bestScore) {
                    bestScore = score
                    bestDir = dir
                }
            }
        }
        return bestDir
    }
}
