(ns jmshelby.monopoly-web.views.board
  "The board, drawn as a 700 by 700 picture. Squares are numbered from Go,
  as 0, and go clockwise from the bottom right corner."
  (:require
   [clojure.string :as str]
   [jmshelby.monopoly.definitions :as defs]
   [jmshelby.monopoly-web.labels :as labels]
   [jmshelby.monopoly-web.views.parts :as parts]))

;; ======= Colors ==============================

(def ^:private group-colors
  {:brown      "#8a5a3c"
   :light-blue "#9bdcf5"
   :purple     "#d455a0"
   :orange     "#f09a2e"
   :red        "#e2382f"
   :yellow     "#f6dd3c"
   :green      "#2a9a57"
   :blue       "#2d62c9"
   :railroad   "#26332d"
   :utility    "#8fa39a"})

(def ^:private paper "#cfe8d5")
(def ^:private ink "#17342a")

(def ^:private heat-steps
  [[207 232 213] [247 224 138] [245 165 74] [226 83 61] [150 28 72]])

(defn- heat-color
  "The color for a share of the most landings, from 0 to 1. The square root
  keeps a very popular square from making all the others look alike."
  [share]
  (let [place     (* (js/Math.sqrt share) (dec (count heat-steps)))
        step      (min (int place) (- (count heat-steps) 2))
        [from to] (subvec heat-steps step (+ step 2))
        mix       (fn [a b] (js/Math.round (+ a (* (- place step) (- b a)))))]
    (str "rgb(" (str/join "," (map mix from to)) ")")))

(defn- heat-text-color [share]
  (if (< share 0.66) "#000" "#fff"))

;; ======= Places ==============================

;; Everything on a square is placed as if the square were in the bottom row,
;; then turned to its side of the board, a quarter turn at a time.

(defn- turn-point [[x y] quarters]
  (nth (iterate (fn [[x y]] [(- 700 y) x]) [x y]) quarters))

(defn- turn-box [[x y w h] quarters]
  (let [[ax ay] (turn-point [x y] quarters)
        [bx by] (turn-point [(+ x w) (+ y h)] quarters)]
    [(min ax bx) (min ay by) (abs (- bx ax)) (abs (- by ay))]))

(defn- left-edge
  "Where a square starts in the bottom row. The corner is 80 wide, the rest 60."
  [square]
  (- 620 (* 60 (mod square 10))))

(defn- width [square]
  (if (zero? (mod square 10)) 80 60))

(defn- quarters [square]
  (quot square 10))

(defn square-box
  "[x y width height] of a square."
  [square]
  (turn-box [(left-edge square) 620 (width square) 80] (quarters square)))

(defn- token-spot
  "[x y radius] for the token of the player in this seat. Each has their own
  spot on a square, so they don't cover each other. On the heat map they line
  up along the outer edge instead, to leave the count readable."
  [square seat total heat?]
  (let [middle  (+ (left-edge square) (/ (width square) 2))
        columns (if (< 4 total) 3 2)
        spread  (fn [i n gap] (* gap (- i (/ (dec n) 2))))
        [x y r] (cond
                  heat?       [(spread seat total (min 14 (/ 41 (dec total)))) 70 8]
                  (< 4 total) [(spread (rem seat columns) columns 19.5) (+ 40 (spread (quot seat columns) 2 22)) 8.5]
                  :else       [(spread (rem seat columns) columns 22) (+ 40 (spread (quot seat columns) 2 22)) 10])
        [cx cy] (turn-point [(+ middle x) (+ 620 y)] (quarters square))]
    [cx cy r]))

;; ======= Squares =============================

(def ^:private squares
  "What's always on each square."
  (let [group (into {}
                    (map (juxt :name #(or (:group-name %) (:type %))))
                    (:properties defs/board))]
    (vec (map-indexed
          (fn [square {:keys [type name]}]
            (merge {:label (labels/square-label square)}
                   (case type
                     :property   {:property name :color (group-colors (group name))}
                     :go         {:lines ["GO"] :size 24}
                     :jail       {:lines ["JAIL"] :size 22}
                     :free       {:lines ["FREE"] :size 22}
                     :go-to-jail {:lines ["TO" "JAIL"] :size 22}
                     :card       {:lines ["?"] :size 28}
                     :tax        {:lines ["TAX"] :size 18})))
          (:cells defs/board)))))

(defn out?
  "Whether the player in this seat, counting from 0, is bankrupt. Someone with
  no money is still in while they own something."
  [{:keys [worth owners]} seat]
  (and (zero? (nth worth seat))
       (not-any? #(= seat (:player %)) (vals owners))))

(defn- description
  "What a square shows, in words."
  [label {:keys [player houses] :or {houses 0}} players landings]
  (str/join ", "
            (cond-> [label]
              player         (conj (str "owned by " (:name (nth players player))))
              (= 5 houses)   (conj "hotel")
              (< 0 houses 5) (conj (labels/counted houses "house"))
              landings       (conj (labels/counted landings "landing")))))

(defn- rect [[x y w h] attributes]
  [:rect (merge {:x x :y y :width w :height h} attributes)])

(defn- text
  "Lines of text around a point."
  [[x y] size attributes lines]
  (into [:<>]
        (map-indexed (fn [i line]
                       [:text (merge {:x           x
                                      :y           (+ y (* size (- i (/ (dec (count lines)) 2))))
                                      :dy          "0.36em"
                                      :font-size   size
                                      :font-weight 600
                                      :text-anchor "middle"
                                      :fill        ink}
                                     attributes)
                        line])
                     lines)))

(defn- buildings [x houses place]
  (if (= 5 houses)
    [rect (place [(+ x 4) 623 26 10]) {:class "hotel" :fill "#b3120f" :stroke "#fff"}]
    (into [:<>]
          (for [i (range houses)]
            [rect (place [(+ x 4 (* 13 i)) 623 10 10]) {:class "house" :fill "#0b5c2c" :stroke "#fff"}]))))

(defn- square
  "One square. landings is nil when the heat map is off."
  [number {:keys [player houses] :as owned} players landings most]
  (let [{:keys [label property color lines size]} (squares number)
        x      (left-edge number)
        w      (width number)
        place  #(turn-box % (quarters number))
        middle (turn-point [(+ x (/ w 2)) 660] (quarters number))
        share  (when landings (/ landings most))]
    [:g
     [:title (description label owned players landings)]
     [rect (place [x 620 w 80])
      {:class "square" :fill (if share (heat-color share) paper) :stroke "#4d6b5c"}]
     (when property
       [rect (place [x 620 w 16]) {:class "group" :fill color}])
     (cond
       landings
       [text middle 24 {:class "count" :fill (heat-text-color share)} [(str landings)]]

       owned
       [:<>
        [rect (place [(+ x 4) 686 (- w 8) 10]) {:class "outline" :rx 3 :fill "#10231b"}]
        [rect (place [(+ x 5.5) 687.5 (- w 11) 7])
         {:class "owner" :rx 2 :fill (parts/seat-color (:color (nth players player)))}]
        [buildings x houses place]]

       lines
       [text middle size nil lines])]))

(defn- heat-key [most]
  [:<>
   (into [:<>]
         (for [i (range 20)]
           [rect [(+ 210 (* 14 i)) 520 14.5 16] {:fill (heat-color (/ i 19))}]))
   [text [210 558] 24 {:text-anchor "start"} ["0"]]
   [text [490 558] 24 {:text-anchor "end"} [(labels/counted most "landing")]]])

(defn board
  "The board after a turn. frame is a frame of a recording with :owners as the
  map of who owns what, or nil for an empty board. heat is how often each
  square was landed on, to color the squares by it, or nil."
  [{:keys [frame players heat]}]
  (let [most (when heat (max 1 (apply max heat)))]
    [:svg.board {:viewBox "0 0 700 700" :role "img" :aria-label "Game board"}
     [:rect {:width 700 :height 700 :fill "#b5d6be"}]
     (into [:<>]
           (for [number (range 40)]
             [square number (get (:owners frame) (:property (squares number))) players
              (when heat (nth heat number)) most]))
     (when heat [heat-key most])
     (when frame
       (into [:<>]
             (for [[seat {:keys [name color]}] (map-indexed vector players)
                   :when (not (out? frame seat))
                   :let [[x y r] (token-spot (nth (:cells frame) seat) seat (count players) (some? heat))]]
               [:circle {:cx x :cy y :r r :fill (parts/seat-color color) :stroke "#0c1a15" :stroke-width 3}
                [:title name]])))]))
