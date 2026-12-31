public extension Array where Element: Sendable {
    /// Asks for every element at once and returns the answers in the array's
    /// order. For reads that do not need one another: in turn, a screen waits
    /// for the sum of them.
    func sideBySide<Answer: Sendable>(
        _ answer: @escaping @Sendable (Element) async -> Answer
    ) async -> [Answer] {
        await withTaskGroup(of: (Int, Answer).self) { group in
            for (index, element) in enumerated() {
                group.addTask { (index, await answer(element)) }
            }
            var answers = [Answer?](repeating: nil, count: count)
            for await (index, answer) in group { answers[index] = answer }
            return answers.compactMap { $0 }
        }
    }
}
