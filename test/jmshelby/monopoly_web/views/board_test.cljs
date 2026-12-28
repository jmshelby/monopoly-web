(ns jmshelby.monopoly-web.views.board-test
  (:require
   [cljs.test :refer [deftest is testing]]
   [clojure.string :as str]
   [reagent.dom.server :refer [render-to-static-markup]]
   [jmshelby.monopoly-web.labels :as labels]
   [jmshelby.monopoly-web.views.board :as board]))

(def ^:private players
  (mapv (fn [i name] {:id (str i) :name name :color (- 5 i) :strategy :steady :settings {}})
        (range)
        ["Leo" "Maya" "Nina" "Omar" "Ruth" "Sam"]))

(def ^:private frame
  {:tx     90
   :cells  [0 39 10 10 24 5]
   ;; Nina is out. Sam has nothing left either, but is still in
   :cash   [500 20 0 0 20 0]
   :worth  [900 120 0 50 20 0]
   :out    #{2}
   :owners {:boardwalk        {:player 0 :houses 5}
            :park-place       {:player 0 :houses 3}
            :reading-railroad {:player 1 :houses 0}
            :oriental-ave     {:player 3 :houses 0}}})

;; ======= Reading the drawing =================

(defn- draw [options]
  (render-to-static-markup [board/board (merge {:frame frame :players players} options)]))

(defn- elements
  "Every element of a kind, as a map of its attributes, plus its :text."
  [html tag]
  (for [[_ attributes text] (re-seq (re-pattern (str "<" tag "\\b([^>]*)>([^<]*)")) html)]
    (into {:text (str/replace text "&amp;" "&")}
          (for [[_ k v] (re-seq #"([\w-]+)=\"([^\"]*)\"" attributes)]
            [(keyword k) v]))))

(defn- rects [html class]
  (filter #(= class (:class %)) (elements html "rect")))

(defn- counts [html]
  (filter #(= "count" (:class %)) (elements html "text")))

(defn- square-titles [html]
  (map :text (take 40 (elements html "title"))))

;; ======= The board ===========================

(deftest every-square-is-there
  (let [html (draw {:frame nil})]
    (is (= (map labels/square-label (range 40)) (square-titles html)))
    (is (= 40 (count (rects html "square"))))
    (is (= {"GO" 1 "FREE" 1 "TO" 1 "JAIL" 2 "TAX" 2 "?" 6}
           (frequencies (map :text (elements html "text")))))
    (testing "and nothing else before a game"
      (is (empty? (elements html "circle")))
      (is (empty? (rects html "owner"))))))

(deftest groups-have-their-colors
  (is (= {"#2d62c9" 2 "#8a5a3c" 2 "#9bdcf5" 3 "#d455a0" 3 "#f09a2e" 3 "#e2382f" 3 "#f6dd3c" 3 "#2a9a57" 3
          ;; Railroads and utilities
          "#26332d" 4 "#8fa39a" 2}
         (frequencies (map :fill (rects (draw {:frame nil}) "group"))))))

(deftest squares-dont-overlap
  (let [boxes (map board/square-box (range 40))]
    (is (= 40 (count (distinct boxes))))
    (testing "the first is the bottom right corner, and the rest go clockwise"
      (is (= [[620 620 80 80] [560 620 60 80] [0 620 80 80] [0 560 80 60] [0 0 80 80] [80 0 60 80]
              [620 0 80 80] [620 80 80 60] [620 560 80 60]]
             (map board/square-box [0 1 10 11 20 21 30 31 39]))))
    (testing "all of them inside the picture, leaving the middle empty"
      (is (= (- (* 700 700) (* 540 540))
             (reduce + (map (fn [[_ _ w h]] (* w h)) boxes)))))
    (testing "drawn in those places"
      (is (= boxes
             (for [{:keys [x y width height]} (rects (draw {}) "square")]
               (mapv js/parseFloat [x y width height])))))))

(deftest one-picture-to-a-screen-reader
  (let [name-of (fn [options] (:aria-label (first (elements (draw options) "svg"))))]
    (is (= "Game board. Leo owns 2 properties, Maya owns 1 property, Nina is bankrupt, Omar owns 1 property, Ruth owns 0 properties and Sam owns 0 properties."
           (name-of {})))
    (is (str/starts-with? (name-of {:turn 122 :turns 206}) "Game board, turn 122 of 206. Leo owns"))
    (is (str/starts-with? (name-of {:turn 122}) "Game board, turn 122. Leo owns"))
    (is (= "Game board" (name-of {:frame nil})))
    (testing "and the most popular square on the heat map"
      (is (str/ends-with? (name-of {:heat (assoc (vec (range 40)) 10 160)}) " Most landings: Jail, with 160."))
      (is (not (str/includes? (name-of {:heat (vec (repeat 40 0))}) "landings")))))
  (testing "with none of what's drawn read out piece by piece"
    (is (re-find #"^<svg[^>]* role=\"img\"[^>]*><g aria-hidden=\"true\">.*</g></svg>$" (draw {})))))

(deftest owners-and-buildings
  (let [html (draw {})]
    (testing "markers in the owner's color, whatever their seat"
      (is (= {"var(--p5)" 2 "var(--p4)" 1 "var(--p2)" 1} (frequencies (map :fill (rects html "owner"))))))
    (is (= 1 (count (rects html "hotel"))))
    (is (= 3 (count (rects html "house"))))
    (testing "in words too, as a color alone doesn't say whose it is"
      (is (= ["Reading Railroad, owned by Maya" "Oriental Ave, owned by Omar"
              "Park Place, owned by Leo, 3 houses" "Boardwalk, owned by Leo, hotel"]
             (filter #(str/includes? % "owned") (square-titles html)))))))

(deftest mortgaged-properties
  (let [mortgaged (assoc-in frame [:owners :oriental-ave :mortgaged] true)
        marks     #(rects (draw %) "mortgaged")]
    (is (empty? (marks {})))
    (is (= 1 (count (marks {:frame mortgaged}))))
    (is (= {:label "Oriental Ave" :facts ["owned by Omar" "mortgaged"]}
           (board/about 6 {:frame mortgaged :players players})))
    (testing "but not on the heat map, which hides the owners too"
      (is (empty? (marks {:frame mortgaged :heat (vec (repeat 40 0))}))))))

(deftest in-jail-or-visiting
  ;; Nina is out, and Omar is on that square too
  (let [jailed (assoc frame :jail #{3})]
    (is (= 0 (count (elements (draw {}) "path"))))
    (is (= 1 (count (elements (draw {:frame jailed}) "path"))))
    (is (= {:label "Jail" :facts ["Omar is in jail"]} (board/about 10 {:frame jailed :players players})))
    (is (= {:label "Jail" :facts []} (board/about 10 {:frame frame :players players})))
    (is (= {:label "Go" :facts []} (board/about 0 {:frame jailed :players players})))))

;; ======= Looking at a square =================

(deftest finding-the-square-at-a-point
  (doseq [square (range 40)
          :let [[x y w h] (board/square-box square)]]
    (is (= square (board/square-at (+ x (/ w 2)) (+ y (/ h 2))))))
  (doseq [[x y] [[350 350] [81 81] [-5 300] [300 705]]]
    (is (nil? (board/square-at x y)))))

(deftest about-a-square
  (let [about #(board/about % (merge {:frame frame :players players} %2))]
    (is (= {:label "Boardwalk" :facts ["owned by Leo" "hotel"]} (about 39 {})))
    (is (= {:label "Park Place" :facts ["owned by Leo" "3 houses"]} (about 37 {})))
    (is (= {:label "Reading Railroad" :facts ["owned by Maya"]} (about 5 {})))
    (is (= {:label "Baltic Ave" :facts ["nobody owns it"]} (about 3 {})))
    (is (= {:label "Go to Jail" :facts []} (about 30 {})))
    (testing "with its landings on the heat map"
      (is (= ["nobody owns it" "1 landing"] (:facts (about 1 {:heat (vec (range 40))})))))
    (testing "before there's a game"
      (is (= ["nobody owns it"] (:facts (about 39 {:frame nil})))))))

;; ======= Tokens ==============================

(defn- inside? [[cx cy r] [x y w h]]
  (and (<= x (- cx r)) (<= (+ cx r) (+ x w))
       (<= y (- cy r)) (<= (+ cy r) (+ y h))))

(defn- spots [options]
  (for [{:keys [cx cy r]} (elements (draw options) "circle")]
    (map js/parseFloat [cx cy r])))

(deftest tokens-of-everyone-still-in
  (is (= ["var(--p5)" "var(--p4)" "var(--p2)" "var(--p1)" "var(--p0)"]
         (map :fill (elements (draw {}) "circle"))))
  (testing "or nobody"
    (is (empty? (elements (draw {:frame (assoc frame :out (set (range 6)))}) "circle")))))

(deftest tokens-share-a-square
  (doseq [total  [2 3 4 5 6]
          square [0 1 10 13 25 38]
          heat   [nil (vec (repeat 40 3))]
          :let [together (spots {:heat    heat
                                 :players (vec (take total players))
                                 :frame   {:cells  (vec (repeat total square))
                                           :out    #{}
                                           :owners {}}})]]
    (is (= total (count (distinct together))))
    (is (every? #(inside? % (board/square-box square)) together) (str "square " square))
    (when-not heat
      (doseq [[ax ay r :as a] together
              [bx by :as b]   together
              :when (not= a b)]
        (is (<= (* 2 r) (js/Math.hypot (- ax bx) (- ay by))) "tokens cover each other")))))

(defn- walked
  "The points a token goes through, from its keyframes and where it's drawn."
  [route seat total heat]
  (let [[cx cy r] (nth (spots {:heat    heat
                               :players (vec (take total players))
                               :frame   {:cells (vec (repeat total (peek route))) :out #{} :owners {}}})
                       seat)]
    (for [{:keys [transform]} (board/walk-keyframes route seat total (some? heat))
          :let [[dx dy] (map js/parseFloat (re-seq #"-?[\d.]+(?:e-?\d+)?" transform))]]
      [(+ cx dx) (+ cy dy) r])))

(deftest tokens-walk-over-every-square
  (doseq [route [[0 1 2 3 4 5] [8 9 10 11 12] [28 29 30 31] [38 39 0 1] [7 6 5 4]]
          total [2 4 6]
          seat  [0 (dec total)]
          heat  [nil (vec (repeat 40 3))]
          :let  [points (walked route seat total heat)]]
    (is (= (count route) (count points)))
    (is (every? true? (map #(inside? %1 (board/square-box %2)) points route)) (str route))))

(deftest tokens-walk-at-an-even-speed
  (let [route     [8 9 10 11 12]
        keyframes (board/walk-keyframes route 0 4 false)
        offsets   (map :offset keyframes)
        lengths   (map (fn [[ax ay] [bx by]] (js/Math.hypot (- bx ax) (- by ay)))
                       (walked route 0 4 nil) (rest (walked route 0 4 nil)))
        speeds    (map / lengths (map - (rest offsets) offsets))]
    (is (= [0 1] [(first offsets) (last offsets)]))
    (is (apply < offsets))
    (is (every? #(< (abs (- % (first speeds))) 0.001) speeds))
    (testing "and end up where they're drawn"
      (is (= "translate(0px, 0px)" (:transform (last keyframes)))))))

(deftest nobody-walks-without-going-anywhere
  (is (nil? (board/walk-keyframes nil 0 4 false)))
  (testing "such as when a visitor is sent to jail"
    (is (nil? (board/walk-keyframes [10 10] 0 4 false)))))

;; Half as wide as each word is, and how far it reaches above and below its
;; middle, as a share of its size. Measured in the board's font.
(def ^:private word-shapes
  {"GO" [0.81 0.36 0.38], "JAIL" [0.91 0.39 0.6], "FREE" [1.17 0.34 0.36], "TAX" [0.9 0.39 0.36], "?" [0.31 0.36 0.39]})

(deftest words-can-be-read-with-tokens-on-them
  (doseq [total  [1 4 6]
          ;; Nobody ends a turn on Go to Jail
          square [0 2 4 7 10 17 20 22 33 36 38]
          :let [options  {:players (vec (take total players))
                          :frame   {:cells (vec (repeat total square)) :out #{} :owners {}}}
                [x y w h] (board/square-box square)
                {word-x :x word-y :y size :font-size :keys [text]}
                (first (filter (fn [{:keys [x y]}] (inside? [(js/parseFloat x) (js/parseFloat y) 0] (board/square-box square)))
                               (elements (draw options) "text")))
                [word-x word-y size]    (map js/parseFloat [word-x word-y size])
                [half-width above below] (map #(* size %) (word-shapes text))]]
    (is (<= x (- word-x half-width) (+ word-x half-width) (+ x w)) text)
    (is (<= y (- word-y above) (+ word-y below) (+ y h)) text)
    (doseq [[cx cy r] (spots options)
            :let [outside (js/Math.hypot (max 0 (- (- word-x half-width) cx) (- cx (+ word-x half-width)))
                                         (max 0 (- (- word-y above) cy) (- cy (+ word-y below))))]]
      ;; A token's outline adds half its width
      (is (<= (+ r 1.5) outside) (str text " on square " square " under a token")))))

;; ======= Heat map ============================

(def ^:private heat
  (assoc (vec (range 40)) 10 160))

(deftest heat-map
  (let [html (draw {:heat heat})]
    (is (= (map str heat) (map :text (counts html))))
    (testing "in place of the markers and buildings, but with the tokens"
      (is (empty? (mapcat #(rects html %) ["owner" "house" "hotel"])))
      (is (= 5 (count (elements html "circle")))))
    (testing "colors run from none to the most landings"
      (let [fills (map :fill (rects html "square"))]
        (is (= "rgb(207,232,213)" (first fills)))
        (is (= "rgb(150,28,72)" (nth fills 10)))))
    (testing "with a key"
      (is (= ["0" "160 landings"] (map :text (take-last 2 (elements html "text"))))))
    (is (= "Boardwalk, owned by Leo, hotel, 39 landings" (last (square-titles html)))))
  (testing "before anyone has moved"
    (let [html (draw {:heat (vec (repeat 40 0))})]
      (is (= (repeat 40 "0") (map :text (counts html))))
      (is (= #{"rgb(207,232,213)"} (set (map :fill (rects html "square")))))))
  (is (= "1 landing" (:text (last (elements (draw {:heat (assoc (vec (repeat 40 0)) 7 1)}) "text"))))))

(defn- luminance [color]
  (reduce + (map (fn [weight part]
                   (let [c (/ part 255)]
                     (* weight (if (<= c 0.03928) (/ c 12.92) (js/Math.pow (/ (+ c 0.055) 1.055) 2.4)))))
                 [0.2126 0.7152 0.0722]
                 color)))

(defn- contrast [a b]
  (let [[dark light] (sort (map luminance [a b]))]
    (/ (+ light 0.05) (+ dark 0.05))))

(deftest counts-can-be-read-on-every-color
  (doseq [start [0 40 80 120]
          :let [html (draw {:heat (assoc (vec (range start (+ start 40))) 0 160)})]
          [square {:keys [fill]}] (map vector (rects html "square") (counts html))]
    (is (<= 4.5 (contrast (map js/parseInt (re-seq #"\d+" (:fill square)))
                          ({"#000" [0 0 0] "#fff" [255 255 255]} fill)))
        (:fill square))))
