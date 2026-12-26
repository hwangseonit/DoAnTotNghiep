import '../../utils/clinic_images.dart';
import 'package:flutter/material.dart';
import '../../utils/app_colors.dart';
import '../../services/health_plan_service.dart';
import '../../models/service_model.dart';
import '../../services/package_booking_service.dart';
import '../patient/patient_selection_screen.dart';
import '../../services/clinic_booking_service.dart';
import '../booking/service_booking_screen.dart';
import '../../utils/clinic_booking_rules.dart' show ServiceKind;

class ServicesScreen extends StatefulWidget {
  const ServicesScreen({super.key});

  @override
  State<ServicesScreen> createState() => _ServicesScreenState();
}

class _ServicesScreenState extends State<ServicesScreen> with TickerProviderStateMixin {
  final TextEditingController _searchController = TextEditingController();
  late TabController _tabController;
  String _selectedCategory = 'Tất cả';
  String? _selectedCategoryType; // Type code để gọi API
  String _selectedPriceRange = 'Tất cả';
  bool _isLoading = true;
  List<ServiceModel> _allServices = [];
  String? _errorMessage;
  
  final List<String> _priceRanges = ['Tất cả', 'Dưới 500K', '500K - 1M', '1M - 3M', 'Trên 3M'];
  
  /// Cấu hình mapping type -> UI cho categories
  /// Backend trả về các type: DICH_VU, XET_NGHIEM, CHUAN_DOAN_HINH_ANH, KHAC
  /// 
  /// **Lưu ý:** Type trong database PHẢI khớp với key trong _categoryConfig
  static const Map<String, Map<String, dynamic>> _categoryConfig = {
    'DICH_VU': {'icon': Icons.medical_services, 'title': 'Gói khám', 'color': Colors.blue},
    'XET_NGHIEM': {'icon': Icons.science, 'title': 'Xét nghiệm', 'color': Colors.green},
  };
  
  // Danh sách categories sẽ được build TỰ ĐỘNG từ services
  List<Map<String, dynamic>> _categories = [];
  
  @override
  void initState() {
    super.initState();
    // Số tab thực tế khi màn mở: chỉ "Tất cả" (các tab loại dịch vụ được thêm sau khi tải xong, xem _buildCategoriesFromServices).
    _tabController = TabController(length: _categories.length + 1, vsync: this);
    _loadServices();
  }
  
  Future<void> _loadServices({String? filterType}) async {
    setState(() {
      _isLoading = true;
      _errorMessage = null;
    });
    
    try {
      // Gọi API với type parameter nếu có
      final result = await HealthPlanService.getAllServices(
        type: filterType ?? _selectedCategoryType,
      );
      print('API Response (type: ${filterType ?? _selectedCategoryType}): $result'); // Debug log
      
      if (result['success']) {
        final dynamic rawData = result['data'];
        print('Raw data type: ${rawData.runtimeType}'); // Debug log
        
        if (rawData == null) {
          print('Warning: data is null');
          setState(() {
            _allServices = [];
            _buildCategoriesFromServices();
            _isLoading = false;
          });
          return;
        }
        
        final List<dynamic> servicesData = rawData is List ? rawData : [];
        print('Services data count: ${servicesData.length}'); // Debug log
        
        // Parse each service with error handling
        final List<ServiceModel> services = [];
        for (var i = 0; i < servicesData.length; i++) {
          try {
            final json = servicesData[i];
            print('Parsing service $i: $json'); // Debug log
            
            if (json is Map<String, dynamic>) {
              services.add(ServiceModel.fromJson(json));
            } else if (json is Map) {
              // Convert Map to Map<String, dynamic>
              final convertedMap = Map<String, dynamic>.from(json);
              services.add(ServiceModel.fromJson(convertedMap));
            } else {
              print('Warning: service $i is not a Map: ${json.runtimeType}');
            }
          } catch (e, stackTrace) {
            print('Error parsing service $i: $e'); // Debug log
            print('Stack trace: $stackTrace');
          }
        }
        
        // Chỉ dùng data từ API
        setState(() {
          _allServices = services;
          _buildCategoriesFromServices(); // Tự động build categories
          _isLoading = false;
        });
      } else {
        setState(() {
          _allServices = [];
          _buildCategoriesFromServices();
          _isLoading = false;
        });
      }
    } catch (e, stackTrace) {
      print('Error loading services: $e'); // Debug log
      print('Stack trace: $stackTrace'); // Debug log
      setState(() {
        _allServices = [];
        _buildCategoriesFromServices();
        _isLoading = false;
      });
    }
  }
  
  // Tự động build danh sách categories từ services có trong hệ thống
  void _buildCategoriesFromServices() {
    // Lấy danh sách unique types từ services
    final Set<String> uniqueTypes = _allServices.map((s) => s.type).toSet();
    
    // Build categories từ config
    _categories = uniqueTypes
        .where((type) => _categoryConfig.containsKey(type)) // Chỉ lấy type đã được config
        .map((type) {
          final config = _categoryConfig[type]!;
          return {
            'icon': config['icon'],
            'title': config['title'],
            'color': config['color'],
            'type': type,
          };
        })
        .toList();
    
    // Sort theo thứ tự trong config (optional)
    _categories.sort((a, b) {
      final indexA = _categoryConfig.keys.toList().indexOf(a['type']);
      final indexB = _categoryConfig.keys.toList().indexOf(b['type']);
      return indexA.compareTo(indexB);
    });
    
    // Update TabController với số lượng tab mới (Tất cả + categories)
    final newLength = _categories.length + 1;
    if (_tabController.length != newLength) {
      final oldController = _tabController;
      final oldIndex = oldController.index;
      _tabController = TabController(
        length: newLength,
        vsync: this,
        initialIndex: oldIndex < newLength ? oldIndex : 0,
      );
      // Hủy controller cũ SAU khung hình hiện tại: TabBar cũ còn gắn listener tới nó cho tới khi dựng lại với controller mới.
      WidgetsBinding.instance.addPostFrameCallback((_) => oldController.dispose());
    }
    
    print('Built ${_categories.length} categories from services: ${_categories.map((c) => c['type']).toList()}');
  }
  
  List<ServiceModel> get _filteredServices {
    return _allServices.where((service) {
      // Backend đã filter theo category type rồi, không cần filter lại ở client
      
      // Filter by price range
      if (_selectedPriceRange != 'Tất cả') {
        final price = service.price;
        if (_selectedPriceRange == 'Dưới 500K' && price >= 500000) return false;
        if (_selectedPriceRange == '500K - 1M' && (price < 500000 || price >= 1000000)) return false;
        if (_selectedPriceRange == '1M - 3M' && (price < 1000000 || price >= 3000000)) return false;
        if (_selectedPriceRange == 'Trên 3M' && price < 3000000) return false;
      }
      
      // Filter by search query
      if (_searchController.text.isNotEmpty) {
        final query = _searchController.text.toLowerCase();
        return service.name.toLowerCase().contains(query) ||
               (service.description?.toLowerCase().contains(query) ?? false);
      }
      
      return true;
    }).toList();
  }
  
  List<ServiceModel> get _servicesByTab {
    final tabIndex = _tabController.index;
    if (tabIndex == 0) return _filteredServices; // Tất cả
    
    if (tabIndex - 1 >= _categories.length) return _filteredServices; // controller chưa kịp khớp danh sách tab
    final categoryType = _categories[tabIndex - 1]['type'];
    return _filteredServices.where((s) => s.type == categoryType).toList();
  }
  
  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppColors.background,
      body: NestedScrollView(
        headerSliverBuilder: (context, innerBoxIsScrolled) {
          return [
            // App bar
            SliverAppBar(
              floating: true,
              pinned: true,
              backgroundColor: AppColors.primary,
              elevation: 0,
              expandedHeight: 145,
              toolbarHeight: 0, // Remove default toolbar height to prevent white space
              flexibleSpace: FlexibleSpaceBar(
                background: SafeArea(
                  child: Container(
                    decoration: BoxDecoration(
                      gradient: LinearGradient(
                        colors: AppColors.blueGradient,
                        begin: Alignment.topLeft,
                        end: Alignment.bottomRight,
                      ),
                    ),
                    padding: const EdgeInsets.fromLTRB(16, 16, 16, 10),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.center,
                      children: [
                        const Text(
                          'Gói dịch vụ',
                          style: TextStyle(
                            fontSize: 28,
                            fontWeight: FontWeight.w700,
                            color: Colors.white,
                          ),
                        ),
                        const SizedBox(height: 2),
                        Text(
                          '${_filteredServices.length} dịch vụ khả dụng',
                          style: TextStyle(
                            fontSize: 14,
                            color: Colors.white.withOpacity(0.9),
                          ),
                        ),
                        const SizedBox(height: 12),
                        
                        // Search bar
                        Container(
                          height: 40,
                          decoration: BoxDecoration(
                            color: Colors.white,
                            borderRadius: BorderRadius.circular(24),
                          ),
                          child: TextField(
                            controller: _searchController,
                            onChanged: (value) => setState(() {}),
                            style: const TextStyle(
                              fontSize: 15,
                              color: AppColors.black,
                            ),
                            decoration: InputDecoration(
                              hintText: 'Tìm kiếm dịch vụ...',
                              hintStyle: TextStyle(
                                fontSize: 15,
                                color: AppColors.grey,
                              ),
                              prefixIcon: Icon(
                                Icons.search,
                                color: AppColors.grey,
                                size: 22,
                              ),
                              suffixIcon: _searchController.text.isNotEmpty
                                  ? IconButton(
                                      icon: Icon(Icons.clear, color: AppColors.grey),
                                      onPressed: () {
                                        _searchController.clear();
                                        setState(() {});
                                      },
                                    )
                                  : null,
                              border: InputBorder.none,
                              isDense: true,
                              contentPadding: const EdgeInsets.symmetric(vertical: 8),
                            ),
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            ),
            
            // Filters
            SliverToBoxAdapter(
              child: Container(
                color: Colors.white,
                padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 12),
                child: Column(
                  children: [
                    Row(
                      children: [
                        // Category filter
                        Expanded(
                          child: _buildFilterChip(
                            icon: Icons.category,
                            label: _selectedCategory == 'Tất cả' ? 'Loại dịch vụ' : _selectedCategory,
                            onTap: () => _showCategoryPicker(),
                          ),
                        ),
                        const SizedBox(width: 12),
                        
                        // Price filter
                        Expanded(
                          child: _buildFilterChip(
                            icon: Icons.price_change,
                            label: _selectedPriceRange == 'Tất cả' ? 'Giá' : _selectedPriceRange,
                            onTap: () => _showPricePicker(),
                          ),
                        ),
                      ],
                    ),
                  ],
                ),
              ),
            ),
            
            // Category tabs
            SliverPersistentHeader(
              pinned: true,
              delegate: _SliverAppBarDelegate(
                TabBar(
                  // Controller hoặc danh sách tab đổi (tab loại dịch vụ xuất hiện sau khi tải xong) → dựng lại thanh lọc.
                  key: ObjectKey(_tabController),
                  controller: _tabController,
                  isScrollable: true,
                  labelColor: AppColors.primary,
                  unselectedLabelColor: AppColors.grey,
                  labelStyle: const TextStyle(
                    fontSize: 15,
                    fontWeight: FontWeight.w600,
                  ),
                  unselectedLabelStyle: const TextStyle(
                    fontSize: 15,
                    fontWeight: FontWeight.w500,
                  ),
                  indicator: UnderlineTabIndicator(
                    borderSide: BorderSide(
                      width: 3,
                      color: AppColors.primary,
                    ),
                    insets: const EdgeInsets.symmetric(horizontal: 16),
                  ),
                  onTap: (index) => setState(() {}),
                  tabs: [
                    const Tab(text: 'Tất cả'),
                    ..._categories.map((cat) => Tab(text: cat['title'] as String)),
                  ],
                ),
              ),
            ),
          ];
        },
        body: Container(
          color: AppColors.background,
          child: _buildServicesList(),
        ),
      ),
    );
  }
  
  Widget _buildFilterChip({
    required IconData icon,
    required String label,
    required VoidCallback onTap,
  }) {
    return InkWell(
      onTap: onTap,
      borderRadius: BorderRadius.circular(24),
      child: Container(
        height: 42,
        padding: const EdgeInsets.symmetric(horizontal: 16),
        decoration: BoxDecoration(
          color: AppColors.lightGrey,
          borderRadius: BorderRadius.circular(24),
          border: Border.all(
            color: label != 'Tất cả' && label != 'Giá' 
                ? AppColors.primary.withOpacity(0.3)
                : Colors.transparent,
          ),
        ),
        child: Row(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Icon(icon, size: 18, color: AppColors.grey),
            const SizedBox(width: 8),
            Flexible(
              child: Text(
                label,
                style: TextStyle(
                  fontSize: 14,
                  fontWeight: FontWeight.w500,
                  color: AppColors.black,
                ),
                overflow: TextOverflow.ellipsis,
              ),
            ),
            const SizedBox(width: 4),
            Icon(Icons.arrow_drop_down, size: 20, color: AppColors.grey),
          ],
        ),
      ),
    );
  }
  
  Widget _buildServicesList() {
    final services = _servicesByTab;
    
    if (_isLoading) {
      return const Center(
        child: CircularProgressIndicator(),
      );
    }
    
    if (_errorMessage != null) {
      return Center(
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Icon(
              Icons.error_outline,
              size: 80,
              color: AppColors.grey.withOpacity(0.5),
            ),
            const SizedBox(height: 16),
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 40),
              child: Text(
                _errorMessage!,
                style: TextStyle(
                  fontSize: 16,
                  color: AppColors.grey,
                  fontWeight: FontWeight.w500,
                ),
                textAlign: TextAlign.center,
              ),
            ),
            const SizedBox(height: 16),
            ElevatedButton(
              onPressed: _loadServices,
              style: ElevatedButton.styleFrom(
                backgroundColor: AppColors.primary,
                foregroundColor: Colors.white,
                padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 12),
              ),
              child: const Text('Thử lại'),
            ),
          ],
        ),
      );
    }
    
    if (services.isEmpty) {
      return Center(
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Icon(
              Icons.search_off,
              size: 80,
              color: AppColors.grey.withOpacity(0.5),
            ),
            const SizedBox(height: 16),
            Text(
              'Không tìm thấy dịch vụ phù hợp',
              style: TextStyle(
                fontSize: 16,
                color: AppColors.grey,
                fontWeight: FontWeight.w500,
              ),
            ),
          ],
        ),
      );
    }
    
    return RefreshIndicator(
      onRefresh: _loadServices,
      child: ListView.builder(
        padding: const EdgeInsets.all(16),
        itemCount: services.length,
        itemBuilder: (context, index) {
          return Padding(
            padding: const EdgeInsets.only(bottom: 16),
            child: _buildEnhancedServiceCard(services[index]),
          );
        },
      ),
    );
  }

  Widget _buildEnhancedServiceCard(ServiceModel service) {
    return InkWell(
      onTap: () => _showServiceDetail(service),
      borderRadius: BorderRadius.circular(16),
      child: Container(
        decoration: BoxDecoration(
          color: Colors.white,
          borderRadius: BorderRadius.circular(16),
          boxShadow: [
            BoxShadow(
              color: Colors.black.withOpacity(0.06),
              blurRadius: 12,
              offset: const Offset(0, 4),
            ),
          ],
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            // Header with image and category
            Container(
              height: 140,
              decoration: BoxDecoration(
                gradient: LinearGradient(
                  begin: Alignment.topLeft,
                  end: Alignment.bottomRight,
                  colors: [
                    AppColors.primary.withOpacity(0.1),
                    AppColors.primary.withOpacity(0.05),
                  ],
                ),
                borderRadius: const BorderRadius.only(
                  topLeft: Radius.circular(16),
                  topRight: Radius.circular(16),
                ),
              ),
              clipBehavior: Clip.antiAlias,
              child: Stack(
                children: [
                  Positioned.fill(
                    child: ClipRRect(
                      borderRadius: const BorderRadius.only(
                        topLeft: Radius.circular(16),
                        topRight: Radius.circular(16),
                      ),
                      child: ClinicPhoto(
                        key: Key('svc-photo-${service.code}'),
                        path: servicePhotoOf(service.code),
                        radius: 0,
                        fallbackIcon: _getCategoryIcon(service.type),
                      ),
                    ),
                  ),
                  // Type badge
                  Positioned(
                    top: 12,
                    left: 12,
                    child: Container(
                      padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
                      decoration: BoxDecoration(
                        color: AppColors.primary,
                        borderRadius: BorderRadius.circular(20),
                      ),
                      child: Text(
                        service.getCategory(),
                        style: const TextStyle(
                          fontSize: 12,
                          fontWeight: FontWeight.w600,
                          color: Colors.white,
                        ),
                      ),
                    ),
                  ),
                  
                  // Rating and bookings
                  Positioned(
                    top: 12,
                    right: 12,
                    child: Container(
                      padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
                      decoration: BoxDecoration(
                        color: Colors.white,
                        borderRadius: BorderRadius.circular(20),
                      ),
                      child: Row(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          const Icon(
                            Icons.star,
                            size: 14,
                            color: Colors.amber,
                          ),
                          const SizedBox(width: 4),
                          Text(
                            service.getRating().toStringAsFixed(1),
                            style: const TextStyle(
                              fontSize: 12,
                              fontWeight: FontWeight.w600,
                              color: AppColors.black,
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                ],
              ),
            ),
            
            // Service details
            Padding(
              padding: const EdgeInsets.all(16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  // Title
                  Text(
                    service.name,
                    style: const TextStyle(
                      fontSize: 16,
                      fontWeight: FontWeight.w700,
                      color: AppColors.black,
                      height: 1.3,
                    ),
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                  ),
                  const SizedBox(height: 8),
                  
                  // Description
                  Text(
                    service.description ?? '',
                    style: TextStyle(
                      fontSize: 13,
                      color: AppColors.grey,
                      height: 1.4,
                    ),
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                  ),
                  const SizedBox(height: 12),
                  
                  // Info row
                  Row(
                    children: [
                      Icon(Icons.access_time, size: 14, color: AppColors.grey),
                      const SizedBox(width: 4),
                      Text(
                        service.getDuration(),
                        style: TextStyle(
                          fontSize: 12,
                          color: AppColors.grey,
                        ),
                      ),
                      const SizedBox(width: 12),
                      Icon(Icons.people, size: 14, color: AppColors.grey),
                      const SizedBox(width: 4),
                      Text(
                        '${service.getBookings()} lượt đặt',
                        style: TextStyle(
                          fontSize: 12,
                          color: AppColors.grey,
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 12),
                  const Divider(height: 1),
                  const SizedBox(height: 12),
                  
                  // Price row
                  Row(
                    children: [
                      Expanded(
                        child: Text(
                          '${_formatPrice(service.price.toInt())}đ',
                          style: TextStyle(
                            fontSize: 20,
                            fontWeight: FontWeight.w700,
                            color: AppColors.primary,
                          ),
                        ),
                      ),
                      
                      // Book button
                      ElevatedButton(
                        onPressed: () => _showServiceDetail(service),
                        style: ElevatedButton.styleFrom(
                          backgroundColor: AppColors.primary,
                          foregroundColor: Colors.white,
                          padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 12),
                          elevation: 0,
                          shape: RoundedRectangleBorder(
                            borderRadius: BorderRadius.circular(24),
                          ),
                        ),
                        child: const Text(
                          'Đặt ngay',
                          style: TextStyle(
                            fontSize: 14,
                            fontWeight: FontWeight.w600,
                          ),
                        ),
                      ),
                    ],
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
  
  IconData _getCategoryIcon(String category) {
    switch (category) {
      case 'Khám tổng quát':
        return Icons.medical_services;
      case 'Tim mạch':
        return Icons.favorite;
      case 'Tiêu hóa':
        return Icons.healing;
      case 'Sức khỏe phụ nữ':
        return Icons.pregnant_woman;
      case 'Dành cho trẻ em':
        return Icons.child_care;
      case 'Xét nghiệm':
        return Icons.science;
      default:
        return Icons.local_hospital;
    }
  }
  
  String _formatPrice(int price) {
    return price.toString().replaceAllMapped(
      RegExp(r'(\d{1,3})(?=(\d{3})+(?!\d))'),
      (Match m) => '${m[1]}.',
    );
  }
  
  void _showCategoryPicker() {
    // Tạo danh sách categories từ _categoryConfig
    final List<String> categoryOptions = ['Tất cả'];
    categoryOptions.addAll(_categoryConfig.values.map((e) => e['title'] as String));
    
    showModalBottomSheet(
      context: context,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(20)),
      ),
      builder: (context) {
        return Container(
          padding: const EdgeInsets.all(20),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const Text(
                'Chọn loại dịch vụ',
                style: TextStyle(
                  fontSize: 20,
                  fontWeight: FontWeight.w700,
                  color: AppColors.black,
                ),
              ),
              const SizedBox(height: 20),
              ...categoryOptions.map((category) {
                return ListTile(
                  contentPadding: EdgeInsets.zero,
                  leading: Icon(
                    Icons.medical_services,
                    color: _selectedCategory == category
                        ? AppColors.primary
                        : AppColors.grey,
                  ),
                  title: Text(
                    category,
                    style: TextStyle(
                      fontSize: 16,
                      fontWeight: _selectedCategory == category
                          ? FontWeight.w600
                          : FontWeight.w500,
                      color: _selectedCategory == category
                          ? AppColors.primary
                          : AppColors.black,
                    ),
                  ),
                  trailing: _selectedCategory == category
                      ? Icon(Icons.check, color: AppColors.primary)
                      : null,
                  onTap: () {
                    Navigator.pop(context);
                    setState(() {
                      _selectedCategory = category;
                      // Tìm type code tương ứng
                      if (category == 'Tất cả') {
                        _selectedCategoryType = null;
                      } else {
                        // Tìm type code từ title
                        _selectedCategoryType = _categoryConfig.entries
                            .firstWhere(
                              (entry) => entry.value['title'] == category,
                              orElse: () => MapEntry('', {}),
                            )
                            .key;
                      }
                    });
                    // Reload data với type mới
                    _loadServices();
                  },
                );
              }).toList(),
            ],
          ),
        );
      },
    );
  }
  
  void _showPricePicker() {
    showModalBottomSheet(
      context: context,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(20)),
      ),
      builder: (context) {
        return Container(
          padding: const EdgeInsets.all(20),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const Text(
                'Chọn khoảng giá',
                style: TextStyle(
                  fontSize: 20,
                  fontWeight: FontWeight.w700,
                  color: AppColors.black,
                ),
              ),
              const SizedBox(height: 20),
              ..._priceRanges.map((range) {
                return ListTile(
                  contentPadding: EdgeInsets.zero,
                  leading: Icon(
                    Icons.attach_money,
                    color: _selectedPriceRange == range
                        ? AppColors.primary
                        : AppColors.grey,
                  ),
                  title: Text(
                    range,
                    style: TextStyle(
                      fontSize: 16,
                      fontWeight: _selectedPriceRange == range
                          ? FontWeight.w600
                          : FontWeight.w500,
                      color: _selectedPriceRange == range
                          ? AppColors.primary
                          : AppColors.black,
                    ),
                  ),
                  trailing: _selectedPriceRange == range
                      ? Icon(Icons.check, color: AppColors.primary)
                      : null,
                  onTap: () {
                    setState(() {
                      _selectedPriceRange = range;
                    });
                    Navigator.pop(context);
                  },
                );
              }).toList(),
            ],
          ),
        );
      },
    );
  }
  
  void _showServiceDetail(ServiceModel service) {
    showModalBottomSheet(
      context: context,
      isScrollControlled: true,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(20)),
      ),
      builder: (context) {
        return DraggableScrollableSheet(
          initialChildSize: 0.7,
          minChildSize: 0.5,
          maxChildSize: 0.95,
          expand: false,
          builder: (context, scrollController) {
            return Container(
              padding: const EdgeInsets.all(24),
              child: ListView(
                controller: scrollController,
                children: [
                  // Handle bar
                  Center(
                    child: Container(
                      width: 40,
                      height: 4,
                      margin: const EdgeInsets.only(bottom: 20),
                      decoration: BoxDecoration(
                        color: AppColors.grey.withOpacity(0.3),
                        borderRadius: BorderRadius.circular(2),
                      ),
                    ),
                  ),
                  
                  // Ảnh của chính dịch vụ (cùng ảnh với thẻ ở danh sách)
                  AspectRatio(
                    aspectRatio: 4 / 3,
                    child: ClinicPhoto(
                      key: Key('svc-detail-photo-${service.code}'),
                      path: servicePhotoOf(service.code),
                      radius: 16,
                      fallbackIcon: _getCategoryIcon(service.type),
                    ),
                  ),
                  const SizedBox(height: 16),

                  // Title and rating
                  Row(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Expanded(
                        child: Text(
                          service.name,
                          style: const TextStyle(
                            fontSize: 22,
                            fontWeight: FontWeight.w700,
                            color: AppColors.black,
                            height: 1.3,
                          ),
                        ),
                      ),
                      Container(
                        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
                        decoration: BoxDecoration(
                          color: Colors.amber.withOpacity(0.1),
                          borderRadius: BorderRadius.circular(20),
                        ),
                        child: Row(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            const Icon(Icons.star, size: 16, color: Colors.amber),
                            const SizedBox(width: 4),
                            Text(
                              service.getRating().toStringAsFixed(1),
                              style: const TextStyle(
                                fontSize: 14,
                                fontWeight: FontWeight.w600,
                                color: AppColors.black,
                              ),
                            ),
                          ],
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 16),
                  
                  // Price
                  Container(
                    padding: const EdgeInsets.all(16),
                    decoration: BoxDecoration(
                      color: AppColors.primary.withOpacity(0.05),
                      borderRadius: BorderRadius.circular(12),
                    ),
                    child: Row(
                      children: [
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(
                                'Giá dịch vụ',
                                style: TextStyle(
                                  fontSize: 14,
                                  color: AppColors.grey,
                                ),
                              ),
                              const SizedBox(height: 4),
                              Text(
                                '${_formatPrice(service.price.toInt())}đ',
                                style: TextStyle(
                                  fontSize: 28,
                                  fontWeight: FontWeight.w700,
                                  color: AppColors.primary,
                                ),
                              ),
                            ],
                          ),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 24),
                  
                  // Description
                  if (service.description != null && service.description!.isNotEmpty) ...[
                    const Text(
                      'Mô tả dịch vụ',
                      style: TextStyle(
                        fontSize: 18,
                        fontWeight: FontWeight.w700,
                        color: AppColors.black,
                      ),
                    ),
                    const SizedBox(height: 12),
                    Text(
                      service.description!,
                      style: TextStyle(
                        fontSize: 15,
                        color: AppColors.grey,
                        height: 1.5,
                      ),
                    ),
                    const SizedBox(height: 24),
                  ],
                  
                  // Info cards
                  const Text(
                    'Thông tin chi tiết',
                    style: TextStyle(
                      fontSize: 18,
                      fontWeight: FontWeight.w700,
                      color: AppColors.black,
                    ),
                  ),
                  const SizedBox(height: 12),
                  Row(
                    children: [
                      Expanded(
                        child: _buildInfoCard(
                          Icons.access_time,
                          'Thời gian',
                          service.getDuration(),
                        ),
                      ),
                      const SizedBox(width: 12),
                      Expanded(
                        child: _buildInfoCard(
                          Icons.people,
                          'Đã đặt',
                          '${service.getBookings()} lượt',
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 12),
                  Row(
                    children: [
                      Expanded(
                        child: _buildInfoCard(
                          Icons.category,
                          'Loại dịch vụ',
                          service.getCategory(),
                        ),
                      ),
                      const SizedBox(width: 12),
                      if (service.roomNumber != null)
                        Expanded(
                          child: _buildInfoCard(
                            Icons.meeting_room,
                            'Phòng',
                            service.roomNumber!,
                          ),
                        )
                      else
                        const Expanded(child: SizedBox()),
                    ],
                  ),
                  if (service.roomName != null && service.roomName!.isNotEmpty) ...[
                    const SizedBox(height: 12),
                    _buildInfoCard(
                      Icons.room,
                      'Địa điểm',
                      service.roomName!,
                    ),
                  ],
                  const SizedBox(height: 32),
                  
                  // Action buttons
                  Row(
                    children: [
                      Expanded(
                        child: OutlinedButton(
                          onPressed: () {
                            Navigator.pop(context);
                          },
                          style: OutlinedButton.styleFrom(
                            padding: const EdgeInsets.symmetric(vertical: 16),
                            side: BorderSide(color: AppColors.primary),
                            shape: RoundedRectangleBorder(
                              borderRadius: BorderRadius.circular(12),
                            ),
                          ),
                          child: Text(
                            'Đóng',
                            style: TextStyle(
                              fontSize: 16,
                              fontWeight: FontWeight.w400,
                              color: AppColors.primary,
                            ),
                          ),
                        ),
                      ),
                      const SizedBox(width: 10),
                      Expanded(
                        flex: 2,
                        child: ElevatedButton(
                          onPressed: () async {
                            // Lưu context trước khi async
                            final nav = Navigator.of(context);
                            final scaffold = ScaffoldMessenger.of(context);
                            
                            // Đóng bottom sheet
                            nav.pop();
                            
                            // Hiển thị loading
                            showDialog(
                              context: context,
                              barrierDismissible: false,
                              builder: (ctx) => const Center(
                                child: CircularProgressIndicator(),
                              ),
                            );
                            
                            try {
                              // MOBILE-SYNC-1: GÓI KHÁM (có trong GET /packages) → luồng đặt gói: chọn sẵn đúng gói, người dùng
                              // chọn hồ sơ đã xác thực và giờ do API trả về.
                              if (service.type != 'XET_NGHIEM') {
                                final pk = await PackageBookingService.getPackages();
                                if (!pk.ok) {
                                  nav.pop();
                                  scaffold.showSnackBar(
                                    SnackBar(content: Text(pk.error ?? 'Không tải được danh sách gói khám'), backgroundColor: Colors.red),
                                  );
                                  return;
                                }
                                if (pk.data!.any((p) => p['id'] == service.id)) {
                                  nav.pop();
                                  nav.push(
                                    MaterialPageRoute(
                                      builder: (context) => PatientSelectionScreen(preselectPackageId: service.id),
                                    ),
                                  );
                                  return;
                                }
                              }

                              // MOBILE-SYNC-2: dịch vụ khám / xét nghiệm lẻ (theo web ServiceDetail → AppointmentForm): có trong danh
                              // mục GET /specialty-services và đang mở bán → chọn hồ sơ đã xác thực rồi vào luồng dịch vụ/xét nghiệm
                              // với mục này chọn sẵn; đang tạm ngừng hoặc không có trong danh mục → báo, không đặt theo luồng cũ.
                              final catalog = await ClinicBookingService.getSpecialtyServices();
                              nav.pop();
                              if (!catalog.ok) {
                                scaffold.showSnackBar(
                                  SnackBar(content: Text(catalog.error ?? 'Không thể tải danh sách dịch vụ'), backgroundColor: Colors.red),
                                );
                                return;
                              }
                              final match = catalog.data!.where((c) => c['id'] == service.id).toList();
                              if (match.isEmpty) {
                                scaffold.showSnackBar(
                                  SnackBar(content: Text('${service.name}: chưa mở đặt trực tuyến.')),
                                );
                                return;
                              }
                              if (match.first['salesOpen'] == false) {
                                scaffold.showSnackBar(
                                  SnackBar(
                                    content: Text('${service.name}: đang tạm ngừng nhận đặt lịch trực tuyến. Vui lòng chọn dịch vụ khác hoặc đặt khám với bác sĩ.'),
                                  ),
                                );
                                return;
                              }
                              final kind = match.first['type'] == 'XET_NGHIEM' ? ServiceKind.lab : ServiceKind.specialty;
                              nav.push(
                                MaterialPageRoute(
                                  builder: (context) => PatientSelectionScreen(
                                    nextScreen: (id, name) => ServiceBookingScreen(
                                        kind: kind, patientId: id, patientName: name, preselectServiceId: service.id),
                                  ),
                                ),
                              );
                            } catch (e) {
                              // Đóng loading dialog
                              nav.pop();
                              
                              scaffold.showSnackBar(
                                SnackBar(
                                  content: Text('Lỗi: ${e.toString()}'),
                                  backgroundColor: Colors.red,
                                ),
                              );
                            }
                          },
                          style: ElevatedButton.styleFrom(
                            backgroundColor: AppColors.primary,
                            foregroundColor: Colors.white,
                            padding: const EdgeInsets.symmetric(vertical: 16),
                            elevation: 0,
                            shape: RoundedRectangleBorder(
                              borderRadius: BorderRadius.circular(12),
                            ),
                          ),
                          child: const Text(
                            'Đặt lịch ngay',
                            style: TextStyle(
                              fontSize: 16,
                              fontWeight: FontWeight.w700,
                            ),
                          ),
                        ),
                      ),
                    ],
                  ),
                ],
              ),
            );
          },
        );
      },
    );
  }
  
  Widget _buildInfoCard(IconData icon, String label, String value) {
    return Container(
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: AppColors.lightGrey,
        borderRadius: BorderRadius.circular(12),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Icon(icon, size: 20, color: AppColors.primary),
          const SizedBox(height: 8),
          Text(
            label,
            style: TextStyle(
              fontSize: 12,
              color: AppColors.grey,
            ),
          ),
          const SizedBox(height: 4),
          Text(
            value,
            style: const TextStyle(
              fontSize: 14,
              fontWeight: FontWeight.w600,
              color: AppColors.black,
            ),
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
          ),
        ],
      ),
    );
  }
  
  @override
  void dispose() {
    _searchController.dispose();
    _tabController.dispose();
    super.dispose();
  }
}

// Helper class for sticky tab bar
class _SliverAppBarDelegate extends SliverPersistentHeaderDelegate {
  _SliverAppBarDelegate(this._tabBar);

  final TabBar _tabBar;

  @override
  double get minExtent => _tabBar.preferredSize.height;
  @override
  double get maxExtent => _tabBar.preferredSize.height;

  @override
  Widget build(
    BuildContext context,
    double shrinkOffset,
    bool overlapsContent,
  ) {
    return Container(
      color: Colors.white,
      child: _tabBar,
    );
  }

  @override
  bool shouldRebuild(_SliverAppBarDelegate oldDelegate) {
    // Dựng lại header khi controller đổi, số tab đổi hoặc nhãn tab đổi (trước đây luôn false nên tab mới không hiện).
    final a = oldDelegate._tabBar;
    final b = _tabBar;
    if (!identical(a.controller, b.controller) || a.tabs.length != b.tabs.length) return true;
    for (var i = 0; i < a.tabs.length; i++) {
      final ta = a.tabs[i], tb = b.tabs[i];
      if (ta is Tab && tb is Tab ? ta.text != tb.text : !identical(ta, tb)) return true;
    }
    return false;
  }
}