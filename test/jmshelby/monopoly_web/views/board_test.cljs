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
   :cash   [500 0 0 0 20 10]
   ;; Maya has nothing but a mortgaged property, and Nina is out
   :worth  [900 0 0 50 20 10]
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
  (testing "including someone with no money who still owns something"
    (is (= [false false true false false false] (map #(board/out? frame %) (range 6))))))

(deftest tokens-share-a-square
  (doseq [total  [2 3 4 5 6]
          square [0 1 10 13 25 38]
          heat   [nil (vec (repeat 40 3))]
          :let [together (spots {:heat    heat
                                 :players (vec (take total players))
                                 :frame   {:cells  (vec (repeat total square))
                                           :worth  (vec (repeat total 100))
                                           :owners {}}})]]
    (is (= total (count (distinct together))))
    (is (every? #(inside? % (board/square-box square)) together) (str "square " square))
    (when-not heat
      (doseq [[ax ay r :as a] together
              [bx by :as b]   together
              :when (not= a b)]
        (is (<= (* 2 r) (js/Math.hypot (- ax bx) (- ay by))) "tokens cover each other")))))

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
